package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.AiKnowledgeEntity
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BroadcastLogEntity
import com.example.data.local.database.entities.ContentDraftEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.SavedChatEntity
import com.example.data.model.AiTrainingItem
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotContact
import com.example.data.model.BroadcastCampaign
import com.example.data.model.ContentDraft
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.MatchType
import com.example.data.model.MessageTemplate
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.ProductCategory
import com.example.data.model.RuleCategory
import com.example.util.SecretMasker
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "OfflineFirstShopRepo"

data class CloudSyncSummary(
    val pulledCount: Int,
    val pushedCount: Int
)

/**
 * Offline-First repository backed by the 9-table Room CharmYarDatabase as the single source of truth.
 * Works 100% locally without sign-in, migrates any legacy charmyar_local_store.json data once,
 * and supports optional Firestore cloud sync with updatedAt conflict resolution when signed in.
 */
class OfflineFirstShopRepository(
    private val context: Context,
    private val db: CharmYarDatabase = CharmYarDatabase.getInstance(context),
    private val cloudRepositoryProvider: () -> ShopRepository? = { null }
) : ShopDataSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val legacyLocalStoreFile = File(context.applicationContext.filesDir, "charmyar_local_store.json")

    private val productDao = db.leatherProductDao()
    private val autoReplyDao = db.autoReplyRuleDao()
    private val paymentDao = db.paymentLinkDao()
    private val broadcastDao = db.broadcastLogDao()
    private val savedChatDao = db.savedChatDao()
    private val templateDao = db.messageTemplateDao()
    private val aiKnowledgeDao = db.aiKnowledgeDao()
    private val contentDraftDao = db.contentDraftDao()

    init {
        scope.launch {
            migrateLegacyLocalJsonIfPresent()
            seedDefaultAiKnowledgeIfEmpty()
        }
    }

    private fun currentUserId(): String = runCatching {
        if (FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
            Firebase.auth.currentUser?.uid ?: LOCAL_UID
        } else {
            LOCAL_UID
        }
    }.getOrDefault(LOCAL_UID)

    private fun isSignedInCloud(): Boolean = runCatching {
        FirebaseApp.getApps(context.applicationContext).isNotEmpty() &&
            Firebase.auth.currentUser != null
    }.getOrDefault(false)

    // --- Core ShopDataSource Streams (Room = Single Source of Truth) ---
    override fun observeProducts(): Flow<List<LeatherProduct>> =
        productDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeAutoReplies(): Flow<List<AutoReplyRule>> =
        autoReplyDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observePaymentLinks(): Flow<List<PaymentLink>> =
        paymentDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeBroadcasts(): Flow<List<BroadcastCampaign>> =
        broadcastDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeContacts(): Flow<List<BotContact>> =
        savedChatDao.observeAll().map { list -> list.map { it.toDomain() } }

    // --- Extended Tables Streams (Templates, AI Knowledge, Content Drafts) ---
    fun observeMessageTemplates(): Flow<List<MessageTemplate>> =
        templateDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeAiKnowledge(): Flow<List<AiTrainingItem>> =
        aiKnowledgeDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeContentDrafts(): Flow<List<ContentDraft>> =
        contentDraftDao.observeAll().map { list -> list.map { it.toDomain() } }

    // --- Products ---
    override suspend fun saveProduct(product: LeatherProduct): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = product.title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "نام محصول نمی‌تواند خالی باشد." }
            val now = System.currentTimeMillis()
            val id = product.id.ifBlank { UUID.randomUUID().toString() }
            val existing = productDao.findById(id)
            val entity = LeatherProductEntity.fromDomain(
                p = product.copy(userId = currentUserId(), title = cleanTitle),
                idOverride = id,
                nowMs = now
            ).copy(createdAt = existing?.createdAt ?: now, updatedAt = now)
            productDao.upsert(entity)
            mirrorToCloudAsync { it.saveProduct(entity.toDomain()) }
        }
    }

    override suspend fun deleteProduct(productId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            productDao.deleteById(productId)
            mirrorToCloudAsync { it.deleteProduct(productId) }
        }
    }

    // --- Auto-Reply Rules ---
    override suspend fun saveAutoReply(rule: AutoReplyRule): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = rule.title.trim().take(120)
            val cleanKeywords = rule.keywords.trim().take(300)
            val cleanReply = rule.replyText.trim().take(2000)
            require(cleanTitle.isNotEmpty()) { "عنوان پاسخ خودکار خالی است." }
            require(cleanKeywords.isNotEmpty()) { "حداقل یک کلمه کلیدی وارد کنید." }
            require(cleanReply.isNotEmpty()) { "متن پاسخ خودکار خالی است." }

            val now = System.currentTimeMillis()
            val id = rule.id.ifBlank { UUID.randomUUID().toString() }
            val existing = autoReplyDao.findById(id)
            val entity = AutoReplyRuleEntity.fromDomain(
                r = rule.copy(
                    userId = currentUserId(),
                    title = cleanTitle,
                    keywords = cleanKeywords,
                    replyText = cleanReply,
                    triggerCount = existing?.triggerCount ?: rule.triggerCount.coerceAtLeast(0L)
                ),
                idOverride = id,
                nowMs = now
            ).copy(createdAt = existing?.createdAt ?: now, updatedAt = now)
            autoReplyDao.upsert(entity)
            mirrorToCloudAsync { it.saveAutoReply(entity.toDomain()) }
        }
    }

    override suspend fun toggleAutoReply(ruleId: String, active: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            autoReplyDao.setActive(ruleId, active, System.currentTimeMillis())
            mirrorToCloudAsync { it.toggleAutoReply(ruleId, active) }
        }
    }

    override suspend fun incrementAutoReplyCount(ruleId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            autoReplyDao.incrementTriggerCount(ruleId, System.currentTimeMillis())
            mirrorToCloudAsync { it.incrementAutoReplyCount(ruleId) }
        }
    }

    override suspend fun deleteAutoReply(ruleId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            autoReplyDao.deleteById(ruleId)
            mirrorToCloudAsync { it.deleteAutoReply(ruleId) }
        }
    }

    // --- Payment Links / Orders ---
    override suspend fun createPaymentLink(link: PaymentLink): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = link.title.trim().take(140)
            require(cleanTitle.isNotEmpty()) { "عنوان فاکتور یا لینک پرداخت خالی است." }
            val now = System.currentTimeMillis()
            val id = link.id.ifBlank { UUID.randomUUID().toString() }
            val existingCodes = paymentDao.getAllOnce().map { it.trackingCode }.toSet()
            val uniqueTracking = link.trackingCode.trim().ifBlank {
                com.example.finance.TrackingCodeGenerator.generateUnique(existingCodes = existingCodes, nowMillis = now)
            }
            val safeUrl = if (link.gatewayEnum() == com.example.data.model.GatewayType.CARD_TO_CARD) {
                SecretMasker.sanitizeText(link.url)
            } else {
                link.url.trim()
            }
            val entity = PaymentLinkEntity.fromDomain(
                l = link.copy(
                    userId = currentUserId(),
                    title = cleanTitle,
                    url = safeUrl,
                    trackingCode = uniqueTracking,
                    status = PaymentStatus.PENDING.name
                ),
                idOverride = id,
                nowMs = now
            ).copy(createdAt = now, updatedAt = now)
            paymentDao.upsert(entity)
            mirrorToCloudAsync { it.createPaymentLink(entity.toDomain()) }
            id
        }
    }

    override suspend fun updatePaymentStatus(linkId: String, status: PaymentStatus): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            paymentDao.updateStatus(linkId, status.name, System.currentTimeMillis())
            mirrorToCloudAsync { it.updatePaymentStatus(linkId, status) }
        }
    }

    override suspend fun deletePaymentLink(linkId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            paymentDao.deleteById(linkId)
            mirrorToCloudAsync { it.deletePaymentLink(linkId) }
        }
    }

    // --- Broadcast Logs ---
    override suspend fun logBroadcastCampaign(campaign: BroadcastCampaign): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val id = campaign.id.ifBlank { UUID.randomUUID().toString() }
            val entity = BroadcastLogEntity.fromDomain(
                b = campaign.copy(userId = currentUserId()),
                idOverride = id,
                nowMs = now
            ).copy(createdAt = now, updatedAt = now)
            broadcastDao.upsert(entity)
            mirrorToCloudAsync { it.logBroadcastCampaign(entity.toDomain()) }
        }
    }

    // --- Saved Chats / Contacts ---
    override suspend fun addContact(contact: BotContact): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanChatId = contact.chatId.trim().take(64)
            val cleanName = contact.displayName.trim().take(120)
            require(cleanChatId.isNotEmpty()) { "شناسه چت یا آیدی کانال نمی‌تواند خالی باشد." }
            require(cleanName.isNotEmpty()) { "نام مخاطب یا کانال نمی‌تواند خالی باشد." }
            val now = System.currentTimeMillis()
            val existing = savedChatDao.findByChatId(cleanChatId)
            val id = contact.id.ifBlank { existing?.id ?: UUID.randomUUID().toString() }
            val entity = SavedChatEntity.fromDomain(
                c = contact.copy(userId = currentUserId(), chatId = cleanChatId, displayName = cleanName),
                idOverride = id,
                nowMs = now
            ).copy(createdAt = existing?.createdAt ?: now, updatedAt = now)
            savedChatDao.upsert(entity)
            mirrorToCloudAsync { it.addContact(entity.toDomain()) }
        }
    }

    override suspend fun deleteContact(contactId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            savedChatDao.deleteById(contactId)
            mirrorToCloudAsync { it.deleteContact(contactId) }
        }
    }

    // --- Message Templates CRUD ---
    suspend fun saveMessageTemplate(template: MessageTemplate): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(template.title.trim().isNotEmpty()) { "عنوان قالب پیام خالی است." }
            require(template.body.trim().isNotEmpty()) { "متن قالب پیام خالی است." }
            val id = template.id.ifBlank { "tpl_${UUID.randomUUID().toString().take(8)}" }
            templateDao.upsert(MessageTemplateEntity.fromDomain(template, idOverride = id))
        }
    }

    suspend fun deleteMessageTemplate(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { templateDao.deleteById(id) }
    }

    // --- AI Knowledge CRUD (Room table: ai_knowledge) ---
    suspend fun saveAiKnowledge(item: AiTrainingItem): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(item.title.trim().isNotEmpty()) { "عنوان آموزش هوش مصنوعی خالی است." }
            require(item.content.trim().isNotEmpty()) { "محتوای آموزشی خالی است." }
            val id = item.id.ifBlank { "train_${UUID.randomUUID().toString().take(8)}" }
            aiKnowledgeDao.upsert(AiKnowledgeEntity.fromDomain(item.copy(id = id)))
        }
    }

    suspend fun toggleAiKnowledge(id: String, enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { aiKnowledgeDao.setEnabled(id, enabled, System.currentTimeMillis()) }
    }

    suspend fun deleteAiKnowledge(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { aiKnowledgeDao.deleteById(id) }
    }

    // --- Content Drafts CRUD (Room table: content_drafts) ---
    suspend fun saveContentDraft(draft: ContentDraft): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val id = draft.id.ifBlank { "draft_${UUID.randomUUID().toString().take(8)}" }
            contentDraftDao.upsert(ContentDraftEntity.fromDomain(draft, idOverride = id))
        }
    }

    suspend fun deleteContentDraft(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { contentDraftDao.deleteById(id) }
    }

    // --- Starter Templates (explicit user action) ---
    override suspend fun seedStarterLeatherTemplates(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val uid = currentUserId()
            val starterProducts = listOf(
                LeatherProductEntity(
                    id = "seed_prod_briefcase",
                    userId = uid,
                    title = "کیف اداری دست‌دوز چرم گاوی کلاسیک",
                    category = ProductCategory.BAGS_MEN.name,
                    leatherType = LeatherType.COWHIDE.name,
                    priceToman = 6_850_000L,
                    stockCount = 7L,
                    sizes = "۴۰×۳۰ سانتی‌متر (مناسب لپ‌تاپ ۱۵.۶)",
                    colors = "عسلی کهنه، قهوه‌ای سوخته، مشکی",
                    description = "چرم گاوی تمام‌رخ تبریز با یراق برنجی آنتیک، دوخت موم‌زده و گارانتی ۲۴ ماهه چرم و دوخت.",
                    imageUrl = null,
                    paymentUrl = null,
                    featured = true,
                    createdAt = now,
                    updatedAt = now
                ),
                LeatherProductEntity(
                    id = "seed_prod_oxford",
                    userId = uid,
                    title = "کفش آکسفورد مجلسی چرم طبیعی",
                    category = ProductCategory.SHOES_FORMAL.name,
                    leatherType = LeatherType.COWHIDE.name,
                    priceToman = 5_400_000L,
                    stockCount = 12L,
                    sizes = "۴۰، ۴۱، ۴۲، ۴۳، ۴۴، ۴۵",
                    colors = "قهوه‌ای گردویی، مشکی",
                    description = "رویه چرم گاوی طبیعی، آستر کامل چرم بزی تنفس‌پذیر و کفی طبی ضدلغزش.",
                    imageUrl = null,
                    paymentUrl = null,
                    featured = true,
                    createdAt = now,
                    updatedAt = now
                ),
                LeatherProductEntity(
                    id = "seed_prod_shoulder",
                    userId = uid,
                    title = "کیف دوشی کلاسیک زنانه چرم بزی",
                    category = ProductCategory.BAGS_WOMEN.name,
                    leatherType = LeatherType.GOATSKIN.name,
                    priceToman = 4_250_000L,
                    stockCount = 9L,
                    sizes = "۲۷×۲۰ سانتی‌متر",
                    colors = "عسلی، زرشکی، شتری، مشکی",
                    description = "سبک، لطیف و مقاوم؛ چرم بزی میلینگ طبیعی با قفل برنجی کلاسیک و بند قابل تنظیم.",
                    imageUrl = null,
                    paymentUrl = null,
                    featured = true,
                    createdAt = now,
                    updatedAt = now
                )
            )
            val starterRules = listOf(
                AutoReplyRuleEntity(
                    id = "seed_rule_warranty",
                    userId = uid,
                    title = "اصالت و ضمانت چرم طبیعی",
                    keywords = "اصالت، ضمانت، گارانتی، چرم طبیعی، اصل",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.LEATHER_CARE.name,
                    replyText = "تمامی کیف‌ها و کفش‌های ما از چرم ۱۰۰٪ طبیعی گاوی، بزی و شتر تولید شده و دارای کارت گارانتی ۲۴ ماهه اصالت چرم و دوخت هستند.",
                    paymentLink = null,
                    photoUrl = null,
                    active = true,
                    triggerCount = 0L,
                    createdAt = now,
                    updatedAt = now
                ),
                AutoReplyRuleEntity(
                    id = "seed_rule_sizing",
                    userId = uid,
                    title = "راهنمای انتخاب سایز کفش چرم",
                    keywords = "سایز، اندازه، قالب، کفش، پا",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.SIZING.name,
                    replyText = "قالب کفش‌های چرم طبیعی ما استاندارد است. طول کف پا را به سانتی‌متر بفرستید تا دقیق‌ترین سایز را اعلام کنیم.",
                    paymentLink = null,
                    photoUrl = null,
                    active = true,
                    triggerCount = 0L,
                    createdAt = now,
                    updatedAt = now
                ),
                AutoReplyRuleEntity(
                    id = "seed_rule_payment",
                    userId = uid,
                    title = "نحوه سفارش و لینک پرداخت",
                    keywords = "سفارش، خرید، پرداخت، شماره کارت، لینک",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.PAYMENT.name,
                    replyText = "برای ثبت سفارش، نام محصول، رنگ و سایز را بفرستید تا فاکتور رسمی و لینک پرداخت اختصاصی برایتان ارسال شود.",
                    paymentLink = null,
                    photoUrl = null,
                    active = true,
                    triggerCount = 0L,
                    createdAt = now,
                    updatedAt = now
                ),
                AutoReplyRuleEntity(
                    id = "seed_rule_care",
                    userId = uid,
                    title = "روش نگهداری و واکس چرم",
                    keywords = "واکس، نگهداری، شستشو، خیس، لکه",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.LEATHER_CARE.name,
                    replyText = "برای دوام بیشتر چرم طبیعی، ماهی یک‌بار از واکس کرمی بی‌رنگ استفاده کنید و دور از حرارت مستقیم و الکل نگهداری نمایید.",
                    paymentLink = null,
                    photoUrl = null,
                    active = true,
                    triggerCount = 0L,
                    createdAt = now,
                    updatedAt = now
                )
            )
            productDao.upsertAll(starterProducts)
            autoReplyDao.upsertAll(starterRules)
        }
    }

    /**
     * Optional bidirectional Firestore cloud sync with last-write-wins (updatedAt) conflict resolution.
     * Room always remains authoritative locally; cloud sync runs only when user is authenticated.
     */
    suspend fun syncWithFirestore(): Result<CloudSyncSummary> = withContext(Dispatchers.IO) {
        if (!isSignedInCloud()) {
            return@withContext Result.failure(IllegalStateException("برای همگام‌سازی ابری ابتدا با حساب گوگل وارد شوید."))
        }
        val cloud = cloudRepositoryProvider()
            ?: return@withContext Result.failure(IllegalStateException("سرویس همگام‌سازی Firestore در دسترس نیست."))

        try {
            var pulled = 0
            var pushed = 0

            // 1. Products (updatedAt conflict resolution)
            val remoteProducts = cloud.observeProducts().firstOrNull().orEmpty()
            val localProducts = productDao.getAllOnce().associateBy { it.id }
            val remoteProductMap = remoteProducts.associateBy { it.id }
            for (remote in remoteProducts) {
                val remoteUpdated = remote.updatedAt?.toDate()?.time ?: 0L
                val local = localProducts[remote.id]
                if (local == null || remoteUpdated > local.updatedAt) {
                    productDao.upsert(LeatherProductEntity.fromDomain(remote, idOverride = remote.id, nowMs = remoteUpdated.coerceAtLeast(1L)))
                    pulled++
                }
            }
            for ((id, local) in localProducts) {
                val remote = remoteProductMap[id]
                val remoteUpdated = remote?.updatedAt?.toDate()?.time ?: 0L
                if (remote == null || local.updatedAt > remoteUpdated) {
                    if (cloud.saveProduct(local.toDomain().copy(id = if (remote == null) "" else id)).isSuccess) {
                        pushed++
                    }
                }
            }

            // 2. Auto-reply rules (updatedAt conflict resolution)
            val remoteRules = cloud.observeAutoReplies().firstOrNull().orEmpty()
            val localRules = autoReplyDao.getAllOnce().associateBy { it.id }
            val remoteRuleMap = remoteRules.associateBy { it.id }
            for (remote in remoteRules) {
                val remoteUpdated = remote.updatedAt?.toDate()?.time ?: 0L
                val local = localRules[remote.id]
                if (local == null || remoteUpdated > local.updatedAt) {
                    autoReplyDao.upsert(AutoReplyRuleEntity.fromDomain(remote, idOverride = remote.id, nowMs = remoteUpdated.coerceAtLeast(1L)))
                    pulled++
                }
            }
            for ((id, local) in localRules) {
                val remote = remoteRuleMap[id]
                val remoteUpdated = remote?.updatedAt?.toDate()?.time ?: 0L
                if (remote == null || local.updatedAt > remoteUpdated) {
                    if (cloud.saveAutoReply(local.toDomain().copy(id = if (remote == null) "" else id)).isSuccess) {
                        pushed++
                    }
                }
            }

            // 3. Payment links (pull newer remote records)
            val remoteLinks = cloud.observePaymentLinks().firstOrNull().orEmpty()
            val localLinks = paymentDao.getAllOnce().associateBy { it.id }
            for (remote in remoteLinks) {
                val remoteUpdated = remote.updatedAt?.toDate()?.time ?: 0L
                val local = localLinks[remote.id]
                if (local == null || remoteUpdated > local.updatedAt) {
                    paymentDao.upsert(PaymentLinkEntity.fromDomain(remote, idOverride = remote.id, nowMs = remoteUpdated.coerceAtLeast(1L)))
                    pulled++
                }
            }

            // 4. Contacts (pull newer remote records)
            val remoteContacts = cloud.observeContacts().firstOrNull().orEmpty()
            val localContacts = savedChatDao.getAllOnce().associateBy { it.id }
            for (remote in remoteContacts) {
                val remoteUpdated = remote.updatedAt?.toDate()?.time ?: 0L
                val local = localContacts[remote.id]
                if (local == null || remoteUpdated > local.updatedAt) {
                    savedChatDao.upsert(SavedChatEntity.fromDomain(remote, idOverride = remote.id, nowMs = remoteUpdated.coerceAtLeast(1L)))
                    pulled++
                }
            }

            Result.success(CloudSyncSummary(pulledCount = pulled, pushedCount = pushed))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cloud sync failed: ${SecretMasker.safeMessage(e)}")
            Result.failure(e)
        }
    }

    private fun mirrorToCloudAsync(action: suspend (ShopRepository) -> Any) {
        if (!isSignedInCloud()) return
        val cloud = cloudRepositoryProvider() ?: return
        scope.launch {
            runCatching { action(cloud) }
                .onFailure { Log.w(TAG, "Background cloud mirror skipped: ${SecretMasker.safeMessage(it)}") }
        }
    }

    private suspend fun seedDefaultAiKnowledgeIfEmpty() {
        runCatching {
            if (aiKnowledgeDao.count() > 0) return
            val now = System.currentTimeMillis()
            aiKnowledgeDao.upsertAll(
                listOf(
                    AiKnowledgeEntity(
                        id = "seed_price_guide",
                        title = "بازه قیمت تقریبی محصولات چرم طبیعی",
                        category = "قیمت‌گذاری",
                        content = "حدود قیمت منصفانه بازار چرم طبیعی گاوی دست‌دوز/باکیفیت: کیف پول و جاکارتی ۶۰۰ تا ۱.۴ میلیون تومان، کمربند ۷۵۰ تا ۱.۵ میلیون، کیف دوشی و زنانه ۲.۲ تا ۵.۵ میلیون، کیف اداری و لپ‌تاپ ۳.۵ تا ۸.۵ میلیون، کفش چرم طبیعی مردانه/زنانه ۲.۴ تا ۵.۵ میلیون تومان.",
                        enabled = true,
                        updatedAt = now
                    ),
                    AiKnowledgeEntity(
                        id = "seed_warranty_shipping",
                        title = "ضمانت اصالت چرم و ارسال",
                        category = "قوانین فروشگاه",
                        content = "تمامی محصولات با ضمانت اصالت چرم طبیعی عرضه می‌شوند. ارسال به سراسر ایران با پست پیشتاز یا تیپاکس انجام می‌شود و در صورت نامناسب بودن سایز کفش، امکان تعویض سایز وجود دارد.",
                        enabled = true,
                        updatedAt = now - 1L
                    ),
                    AiKnowledgeEntity(
                        id = "seed_payment_methods",
                        title = "روش‌های پرداخت فعال فروشگاه",
                        category = "پرداخت و اقساط",
                        content = "مشتریان می‌توانند از طریق کیف پول بله، کارت به کارت، و در صورت فعال بودن در فروشگاه، اقساطی با اسنپ‌پی، ترب‌پی یا دیجی‌پی سفارش خود را ثبت کنند.",
                        enabled = true,
                        updatedAt = now - 2L
                    )
                )
            )
        }
    }

    private suspend fun migrateLegacyLocalJsonIfPresent() {
        runCatching {
            if (!legacyLocalStoreFile.exists()) return
            val now = System.currentTimeMillis()
            val root = JSONObject(legacyLocalStoreFile.readText())
            if (productDao.getAllOnce().isEmpty()) {
                val arr = root.optJSONArray("products") ?: JSONArray()
                val items = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    LeatherProductEntity(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        userId = LOCAL_UID,
                        title = o.optString("title"),
                        category = o.optString("category", ProductCategory.BAGS_MEN.name),
                        leatherType = o.optString("leatherType", LeatherType.COWHIDE.name),
                        priceToman = o.optLong("priceToman", 0L),
                        stockCount = o.optLong("stockCount", 0L),
                        sizes = o.optString("sizes"),
                        colors = o.optString("colors"),
                        description = o.optString("description"),
                        imageUrl = o.optString("imageUrl").ifBlank { null },
                        paymentUrl = o.optString("paymentUrl").ifBlank { null },
                        featured = o.optBoolean("featured", false),
                        createdAt = now,
                        updatedAt = now
                    )
                }
                if (items.isNotEmpty()) productDao.upsertAll(items)
            }
            if (autoReplyDao.getAllOnce().isEmpty()) {
                val arr = root.optJSONArray("autoReplies") ?: JSONArray()
                val items = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    AutoReplyRuleEntity(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        userId = LOCAL_UID,
                        title = o.optString("title"),
                        keywords = o.optString("keywords"),
                        matchType = o.optString("matchType", MatchType.CONTAINS.name),
                        category = o.optString("category", RuleCategory.SALES.name),
                        replyText = o.optString("replyText"),
                        paymentLink = o.optString("paymentLink").ifBlank { null },
                        photoUrl = o.optString("photoUrl").ifBlank { null },
                        active = o.optBoolean("active", true),
                        triggerCount = o.optLong("triggerCount", 0L),
                        createdAt = now,
                        updatedAt = now
                    )
                }
                if (items.isNotEmpty()) autoReplyDao.upsertAll(items)
            }
            if (paymentDao.getAllOnce().isEmpty()) {
                val arr = root.optJSONArray("paymentLinks") ?: JSONArray()
                val items = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    PaymentLinkEntity(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        userId = LOCAL_UID,
                        title = o.optString("title"),
                        customerName = o.optString("customerName"),
                        customerChatId = o.optString("customerChatId"),
                        productName = o.optString("productName"),
                        amountToman = o.optLong("amountToman", 0L),
                        gatewayType = o.optString("gatewayType"),
                        url = o.optString("url"),
                        trackingCode = o.optString("trackingCode"),
                        status = o.optString("status", PaymentStatus.PENDING.name),
                        createdAt = now,
                        updatedAt = now
                    )
                }
                if (items.isNotEmpty()) paymentDao.upsertAll(items)
            }
            if (broadcastDao.getAllOnce().isEmpty()) {
                val arr = root.optJSONArray("broadcasts") ?: JSONArray()
                val items = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    BroadcastLogEntity(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        userId = LOCAL_UID,
                        title = o.optString("title"),
                        messageText = o.optString("messageText"),
                        category = o.optString("category", "ALL"),
                        hasPhoto = o.optBoolean("hasPhoto", false),
                        photoLabel = o.optString("photoLabel"),
                        paymentUrl = o.optString("paymentUrl"),
                        recipientCount = o.optLong("recipientCount", 0L),
                        deliveredCount = o.optLong("deliveredCount", 0L),
                        failedCount = o.optLong("failedCount", 0L),
                        status = o.optString("status"),
                        createdAt = now,
                        updatedAt = now
                    )
                }
                if (items.isNotEmpty()) broadcastDao.upsertAll(items)
            }
            if (savedChatDao.getAllOnce().isEmpty()) {
                val arr = root.optJSONArray("contacts") ?: JSONArray()
                val items = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    SavedChatEntity(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        userId = LOCAL_UID,
                        chatId = o.optString("chatId"),
                        displayName = o.optString("displayName"),
                        username = o.optString("username"),
                        segment = o.optString("segment"),
                        notes = o.optString("notes"),
                        createdAt = now,
                        updatedAt = now
                    )
                }
                if (items.isNotEmpty()) savedChatDao.upsertAll(items)
            }
            legacyLocalStoreFile.delete()
        }
    }

    companion object {
        private const val LOCAL_UID = "local_device_user"
    }
}
