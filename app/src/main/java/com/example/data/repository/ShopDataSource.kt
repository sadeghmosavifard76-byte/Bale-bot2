package com.example.data.repository

import android.content.Context
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotContact
import com.example.data.model.BroadcastCampaign
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.MatchType
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.ProductCategory
import com.example.data.model.RuleCategory
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

interface ShopDataSource {
    fun observeProducts(): Flow<List<LeatherProduct>>
    fun observeAutoReplies(): Flow<List<AutoReplyRule>>
    fun observePaymentLinks(): Flow<List<PaymentLink>>
    fun observeBroadcasts(): Flow<List<BroadcastCampaign>>
    fun observeContacts(): Flow<List<BotContact>>

    suspend fun saveProduct(product: LeatherProduct): Result<Unit>
    suspend fun deleteProduct(productId: String): Result<Unit>

    suspend fun saveAutoReply(rule: AutoReplyRule): Result<Unit>
    suspend fun toggleAutoReply(ruleId: String, active: Boolean): Result<Unit>
    suspend fun incrementAutoReplyCount(ruleId: String): Result<Unit>
    suspend fun deleteAutoReply(ruleId: String): Result<Unit>

    suspend fun createPaymentLink(link: PaymentLink): Result<String>
    suspend fun updatePaymentStatus(linkId: String, status: PaymentStatus): Result<Unit>
    suspend fun deletePaymentLink(linkId: String): Result<Unit>

    suspend fun logBroadcastCampaign(campaign: BroadcastCampaign): Result<Unit>

    suspend fun addContact(contact: BotContact): Result<Unit>
    suspend fun deleteContact(contactId: String): Result<Unit>

    suspend fun seedStarterLeatherTemplates(): Result<Unit>
}

/**
 * Fallback local JSON data store used ONLY when the APK was built externally (e.g., GitHub CI)
 * without google-services.json so FirebaseApp is uninitialized. Keeps all Bale Bot management
 * features working smoothly on-device without crashing on startup.
 */
class LocalShopRepository(context: Context) : ShopDataSource {

    private val storeFile = File(context.applicationContext.filesDir, "charmyar_local_store.json")
    private val mutex = Mutex()

    private val _products = MutableStateFlow<List<LeatherProduct>>(emptyList())
    private val _autoReplies = MutableStateFlow<List<AutoReplyRule>>(emptyList())
    private val _paymentLinks = MutableStateFlow<List<PaymentLink>>(emptyList())
    private val _broadcasts = MutableStateFlow<List<BroadcastCampaign>>(emptyList())
    private val _contacts = MutableStateFlow<List<BotContact>>(emptyList())

    init {
        loadFromDisk()
    }

    override fun observeProducts(): Flow<List<LeatherProduct>> = _products.asStateFlow()
    override fun observeAutoReplies(): Flow<List<AutoReplyRule>> = _autoReplies.asStateFlow()
    override fun observePaymentLinks(): Flow<List<PaymentLink>> = _paymentLinks.asStateFlow()
    override fun observeBroadcasts(): Flow<List<BroadcastCampaign>> = _broadcasts.asStateFlow()
    override fun observeContacts(): Flow<List<BotContact>> = _contacts.asStateFlow()

    override suspend fun saveProduct(product: LeatherProduct): Result<Unit> = runLocalMutation {
        val now = Timestamp.now()
        val id = product.id.ifBlank { UUID.randomUUID().toString() }
        val normalized = product.copy(
            id = id,
            userId = LOCAL_UID,
            title = product.title.trim(),
            priceToman = product.priceToman.coerceAtLeast(0L),
            stockCount = product.stockCount.coerceAtLeast(0L),
            sizes = product.sizes.trim(),
            colors = product.colors.trim(),
            description = product.description.trim(),
            imageUrl = product.imageUrl?.trim()?.ifBlank { null },
            paymentUrl = product.paymentUrl?.trim()?.ifBlank { null },
            createdAt = product.createdAt ?: now,
            updatedAt = now
        )
        val updated = _products.value.filterNot { it.id == id } + normalized
        _products.value = updated
    }

    override suspend fun deleteProduct(productId: String): Result<Unit> = runLocalMutation {
        _products.value = _products.value.filterNot { it.id == productId }
    }

    override suspend fun saveAutoReply(rule: AutoReplyRule): Result<Unit> = runLocalMutation {
        val now = Timestamp.now()
        val id = rule.id.ifBlank { UUID.randomUUID().toString() }
        val existing = _autoReplies.value.firstOrNull { it.id == id }
        val normalized = rule.copy(
            id = id,
            userId = LOCAL_UID,
            title = rule.title.trim(),
            keywords = rule.keywords.trim(),
            replyText = rule.replyText.trim(),
            paymentLink = rule.paymentLink?.trim()?.ifBlank { null },
            photoUrl = rule.photoUrl?.trim()?.ifBlank { null },
            triggerCount = existing?.triggerCount ?: rule.triggerCount.coerceAtLeast(0L),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        _autoReplies.value = _autoReplies.value.filterNot { it.id == id } + normalized
    }

    override suspend fun toggleAutoReply(ruleId: String, active: Boolean): Result<Unit> = runLocalMutation {
        _autoReplies.value = _autoReplies.value.map { rule ->
            if (rule.id == ruleId) rule.copy(active = active, updatedAt = Timestamp.now()) else rule
        }
    }

    override suspend fun incrementAutoReplyCount(ruleId: String): Result<Unit> = runLocalMutation {
        _autoReplies.value = _autoReplies.value.map { rule ->
            if (rule.id == ruleId) {
                rule.copy(triggerCount = rule.triggerCount + 1L, updatedAt = Timestamp.now())
            } else {
                rule
            }
        }
    }

    override suspend fun deleteAutoReply(ruleId: String): Result<Unit> = runLocalMutation {
        _autoReplies.value = _autoReplies.value.filterNot { it.id == ruleId }
    }

    override suspend fun createPaymentLink(link: PaymentLink): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val now = Timestamp.now()
                val id = link.id.ifBlank { UUID.randomUUID().toString() }
                val normalized = link.copy(
                    id = id,
                    userId = LOCAL_UID,
                    title = link.title.trim(),
                    customerName = link.customerName.trim(),
                    customerChatId = link.customerChatId.trim(),
                    productName = link.productName.trim(),
                    amountToman = link.amountToman.coerceAtLeast(1000L),
                    url = link.url.trim(),
                    trackingCode = link.trackingCode.ifBlank { "CH-${System.currentTimeMillis() % 100000}" },
                    status = PaymentStatus.PENDING.name,
                    createdAt = now,
                    updatedAt = now
                )
                _paymentLinks.value = listOf(normalized) + _paymentLinks.value.filterNot { it.id == id }
                saveToDisk()
                id
            }
        }
    }

    override suspend fun updatePaymentStatus(linkId: String, status: PaymentStatus): Result<Unit> = runLocalMutation {
        _paymentLinks.value = _paymentLinks.value.map { item ->
            if (item.id == linkId && item.statusEnum() != PaymentStatus.PAID) {
                item.copy(status = status.name, updatedAt = Timestamp.now())
            } else {
                item
            }
        }
    }

    override suspend fun deletePaymentLink(linkId: String): Result<Unit> = runLocalMutation {
        _paymentLinks.value = _paymentLinks.value.filterNot { it.id == linkId }
    }

    override suspend fun logBroadcastCampaign(campaign: BroadcastCampaign): Result<Unit> = runLocalMutation {
        val now = Timestamp.now()
        val id = campaign.id.ifBlank { UUID.randomUUID().toString() }
        val normalized = campaign.copy(
            id = id,
            userId = LOCAL_UID,
            createdAt = now,
            updatedAt = now
        )
        _broadcasts.value = listOf(normalized) + _broadcasts.value.filterNot { it.id == id }
    }

    override suspend fun addContact(contact: BotContact): Result<Unit> = runLocalMutation {
        val now = Timestamp.now()
        val id = contact.id.ifBlank { UUID.randomUUID().toString() }
        val normalized = contact.copy(
            id = id,
            userId = LOCAL_UID,
            chatId = contact.chatId.trim(),
            displayName = contact.displayName.trim(),
            username = contact.username.trim(),
            notes = contact.notes.trim(),
            createdAt = now,
            updatedAt = now
        )
        _contacts.value = _contacts.value.filterNot { it.chatId == normalized.chatId } + normalized
    }

    override suspend fun deleteContact(contactId: String): Result<Unit> = runLocalMutation {
        _contacts.value = _contacts.value.filterNot { it.id == contactId }
    }

    override suspend fun seedStarterLeatherTemplates(): Result<Unit> = runLocalMutation {
        val now = Timestamp.now()
        val starterProducts = listOf(
            LeatherProduct(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_UID,
                title = "کیف اداری دست‌دوز چرم گاوی کلاسیک",
                category = ProductCategory.BAGS_MEN.name,
                leatherType = LeatherType.COWHIDE.name,
                priceToman = 4_850_000L,
                stockCount = 7L,
                sizes = "مناسب لپ‌تاپ ۱۵ اینچ",
                colors = "عسلی، قهوه‌ای سوخته، مشکی",
                description = "چرم گاوی تمام‌رخ تبریز با آستر جیر طبیعی، یراق‌آلات برنجی و ۱۲ ماه ضمانت اصالت چرم.",
                featured = true,
                createdAt = now,
                updatedAt = now
            ),
            LeatherProduct(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_UID,
                title = "کفش رسمی آکسفورد چرم طبیعی",
                category = ProductCategory.SHOES_FORMAL.name,
                leatherType = LeatherType.COWHIDE.name,
                priceToman = 3_690_000L,
                stockCount = 14L,
                sizes = "۴۰ تا ۴۵",
                colors = "مشکی، قهوه‌ای گردویی",
                description = "رویه و آستر تمام چرم طبیعی تنفس‌پذیر با کفی طبی ضدخستگی و زیره مقاوم.",
                featured = true,
                createdAt = now,
                updatedAt = now
            ),
            LeatherProduct(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_UID,
                title = "کیف دوشی زنانه چرم بزی مینیمال",
                category = ProductCategory.BAGS_WOMEN.name,
                leatherType = LeatherType.GOATSKIN.name,
                priceToman = 2_950_000L,
                stockCount = 9L,
                sizes = "۲۴ در ۱۸ سانتی‌متر",
                colors = "زرشکی، عسلی، مشکی",
                description = "سبک، لطیف و مقاوم مناسب استفاده روزمره و مجلسی با بند قابل تنظیم.",
                featured = false,
                createdAt = now,
                updatedAt = now
            )
        )
        val starterRules = listOf(
            AutoReplyRule(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_UID,
                title = "خوش‌آمدگویی فروشگاه چرم طبیعی",
                keywords = "/start, سلام, وقت بخیر",
                matchType = MatchType.CONTAINS.name,
                category = RuleCategory.GENERAL.name,
                replyText = "سلام و خوش آمدید به فروشگاه چرم طبیعی ما 👜👞\nبرای مشاهده قیمت، مشاوره انتخاب سایز کفش یا دریافت لینک پرداخت کافی است نام محصول را بفرستید.",
                active = true,
                triggerCount = 0L,
                createdAt = now,
                updatedAt = now
            ),
            AutoReplyRule(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_UID,
                title = "راهنمای تشخیص اصالت و مراقبت چرم",
                keywords = "چرم طبیعی, اصل, واکس, مراقبت",
                matchType = MatchType.CONTAINS.name,
                category = RuleCategory.LEATHER_CARE.name,
                replyText = "تمامی محصولات با چرم طبیعی گاوی و بزی درجه یک و کارت ضمانت ۱۲ ماهه عرضه می‌شوند. برای دوام بیشتر، هر ماه یک‌بار از واکس کرمی بی‌رنگ استفاده کنید و دور از حرارت مستقیم نگهداری نمایید.",
                active = true,
                triggerCount = 0L,
                createdAt = now,
                updatedAt = now
            ),
            AutoReplyRule(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_UID,
                title = "راهنمای سایز کفش و ثبت سفارش",
                keywords = "سایز, قیمت, سفارش, پرداخت",
                matchType = MatchType.CONTAINS.name,
                category = RuleCategory.SIZING.name,
                replyText = "برای انتخاب دقیق سایز کفش، طول کف پا را به سانتی‌متر بفرستید تا دقیق‌ترین قالب را پیشنهاد دهیم. امکان تعویض سایز و پرداخت امن از طریق لینک پرداخت و فاکتور بله فراهم است.",
                active = true,
                triggerCount = 0L,
                createdAt = now,
                updatedAt = now
            )
        )
        _products.value = _products.value + starterProducts
        _autoReplies.value = _autoReplies.value + starterRules
    }

    private suspend fun runLocalMutation(block: () -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                block()
                saveToDisk()
            }
        }
    }

    private fun loadFromDisk() {
        runCatching {
            if (!storeFile.exists()) return
            val root = JSONObject(storeFile.readText())
            _products.value = root.optJSONArray("products").toList { o ->
                LeatherProduct(
                    id = o.optString("id"),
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
                    featured = o.optBoolean("featured", false)
                )
            }
            _autoReplies.value = root.optJSONArray("autoReplies").toList { o ->
                AutoReplyRule(
                    id = o.optString("id"),
                    userId = LOCAL_UID,
                    title = o.optString("title"),
                    keywords = o.optString("keywords"),
                    matchType = o.optString("matchType", MatchType.CONTAINS.name),
                    category = o.optString("category", RuleCategory.SALES.name),
                    replyText = o.optString("replyText"),
                    paymentLink = o.optString("paymentLink").ifBlank { null },
                    photoUrl = o.optString("photoUrl").ifBlank { null },
                    active = o.optBoolean("active", true),
                    triggerCount = o.optLong("triggerCount", 0L)
                )
            }
            _paymentLinks.value = root.optJSONArray("paymentLinks").toList { o ->
                PaymentLink(
                    id = o.optString("id"),
                    userId = LOCAL_UID,
                    title = o.optString("title"),
                    customerName = o.optString("customerName"),
                    customerChatId = o.optString("customerChatId"),
                    productName = o.optString("productName"),
                    amountToman = o.optLong("amountToman", 0L),
                    gatewayType = o.optString("gatewayType"),
                    url = o.optString("url"),
                    trackingCode = o.optString("trackingCode"),
                    status = o.optString("status", PaymentStatus.PENDING.name)
                )
            }
            _broadcasts.value = root.optJSONArray("broadcasts").toList { o ->
                BroadcastCampaign(
                    id = o.optString("id"),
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
                    status = o.optString("status")
                )
            }
            _contacts.value = root.optJSONArray("contacts").toList { o ->
                BotContact(
                    id = o.optString("id"),
                    userId = LOCAL_UID,
                    chatId = o.optString("chatId"),
                    displayName = o.optString("displayName"),
                    username = o.optString("username"),
                    segment = o.optString("segment"),
                    notes = o.optString("notes")
                )
            }
        }
    }

    private fun saveToDisk() {
        val root = JSONObject()
        root.put("products", JSONArray().apply {
            _products.value.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("title", p.title)
                    put("category", p.category)
                    put("leatherType", p.leatherType)
                    put("priceToman", p.priceToman)
                    put("stockCount", p.stockCount)
                    put("sizes", p.sizes)
                    put("colors", p.colors)
                    put("description", p.description)
                    put("imageUrl", p.imageUrl.orEmpty())
                    put("paymentUrl", p.paymentUrl.orEmpty())
                    put("featured", p.featured)
                })
            }
        })
        root.put("autoReplies", JSONArray().apply {
            _autoReplies.value.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("title", r.title)
                    put("keywords", r.keywords)
                    put("matchType", r.matchType)
                    put("category", r.category)
                    put("replyText", r.replyText)
                    put("paymentLink", r.paymentLink.orEmpty())
                    put("photoUrl", r.photoUrl.orEmpty())
                    put("active", r.active)
                    put("triggerCount", r.triggerCount)
                })
            }
        })
        root.put("paymentLinks", JSONArray().apply {
            _paymentLinks.value.forEach { l ->
                put(JSONObject().apply {
                    put("id", l.id)
                    put("title", l.title)
                    put("customerName", l.customerName)
                    put("customerChatId", l.customerChatId)
                    put("productName", l.productName)
                    put("amountToman", l.amountToman)
                    put("gatewayType", l.gatewayType)
                    put("url", l.url)
                    put("trackingCode", l.trackingCode)
                    put("status", l.status)
                })
            }
        })
        root.put("broadcasts", JSONArray().apply {
            _broadcasts.value.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id)
                    put("title", b.title)
                    put("messageText", b.messageText)
                    put("category", b.category)
                    put("hasPhoto", b.hasPhoto)
                    put("photoLabel", b.photoLabel)
                    put("paymentUrl", b.paymentUrl)
                    put("recipientCount", b.recipientCount)
                    put("deliveredCount", b.deliveredCount)
                    put("failedCount", b.failedCount)
                    put("status", b.status)
                })
            }
        })
        root.put("contacts", JSONArray().apply {
            _contacts.value.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("chatId", c.chatId)
                    put("displayName", c.displayName)
                    put("username", c.username)
                    put("segment", c.segment)
                    put("notes", c.notes)
                })
            }
        })
        val tempFile = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tempFile.writeText(root.toString())
        tempFile.renameTo(storeFile)
    }

    private inline fun <T> JSONArray?.toList(mapper: (JSONObject) -> T): List<T> {
        if (this == null) return emptyList()
        return List(length()) { idx -> mapper(getJSONObject(idx)) }
    }

    companion object {
        private const val LOCAL_UID = "local_device_user"
    }
}
