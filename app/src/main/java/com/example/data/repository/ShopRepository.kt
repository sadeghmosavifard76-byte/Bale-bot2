package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotContact
import com.example.data.model.BroadcastCampaign
import com.example.data.model.BroadcastStatus
import com.example.data.model.ContactSegment
import com.example.data.model.GatewayType
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.MatchType
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.ProductCategory
import com.example.data.model.RuleCategory
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ShopRepository(private val db: FirebaseFirestore) : ShopDataSource {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("برای دسترسی به داده‌های ابری ابتدا با حساب گوگل وارد شوید.")
    }

    private fun userCollection(uid: String, subcollection: String) =
        db.collection("users").document(uid).collection(subcollection)

    private inline fun <reified T> observeUserSubcollection(subcollection: String): Flow<List<T>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/$subcollection"
        emitAll(
            userCollection(uid, subcollection)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(T::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeProducts(): Flow<List<LeatherProduct>> = observeUserSubcollection("products")
    override fun observeAutoReplies(): Flow<List<AutoReplyRule>> = observeUserSubcollection("autoReplies")
    override fun observePaymentLinks(): Flow<List<PaymentLink>> = observeUserSubcollection("paymentLinks")
    override fun observeBroadcasts(): Flow<List<BroadcastCampaign>> = observeUserSubcollection("broadcasts")
    override fun observeContacts(): Flow<List<BotContact>> = observeUserSubcollection("contacts")

    // --- Products CRUD ---
    override suspend fun saveProduct(product: LeatherProduct): Result<Unit> {
        val isEdit = product.id.isNotBlank()
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/products/${product.id}"
        return try {
            val uid = requireUserId()
            val cleanTitle = product.title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "نام محصول نمی‌تواند خالی باشد." }
            val price = product.priceToman.coerceIn(0L, 1_000_000_000L)
            val stock = product.stockCount.coerceIn(0L, 100_000L)

            if (isEdit) {
                val docRef = userCollection(uid, "products").document(product.id)
                docPath = docRef.path
                val updateMap = mutableMapOf<String, Any>(
                    "title" to cleanTitle,
                    "category" to product.categoryEnum().name,
                    "leatherType" to product.leatherTypeEnum().name,
                    "priceToman" to price,
                    "stockCount" to stock,
                    "sizes" to product.sizes.trim().take(120),
                    "colors" to product.colors.trim().take(120),
                    "description" to product.description.trim().take(1500),
                    "featured" to product.featured,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                product.imageUrl?.trim()?.take(1000)?.let { if (it.isNotEmpty()) updateMap["imageUrl"] = it }
                product.paymentUrl?.trim()?.take(1000)?.let { if (it.isNotEmpty()) updateMap["paymentUrl"] = it }
                docRef.update(updateMap).await()
            } else {
                val docRef = userCollection(uid, "products").document()
                docPath = docRef.path
                val createMap = mapOf<String, Any?>(
                    "userId" to uid,
                    "title" to cleanTitle,
                    "category" to product.categoryEnum().name,
                    "leatherType" to product.leatherTypeEnum().name,
                    "priceToman" to price,
                    "stockCount" to stock,
                    "sizes" to product.sizes.trim().take(120),
                    "colors" to product.colors.trim().take(120),
                    "description" to product.description.trim().take(1500),
                    "imageUrl" to product.imageUrl?.trim()?.take(1000)?.ifEmpty { null },
                    "paymentUrl" to product.paymentUrl?.trim()?.take(1000)?.ifEmpty { null },
                    "featured" to product.featured,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isEdit) OperationType.UPDATE else OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteProduct(productId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/products/$productId"
        return try {
            val uid = requireUserId()
            require(productId.isNotBlank())
            val docRef = userCollection(uid, "products").document(productId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Auto-Reply Rules CRUD ---
    override suspend fun saveAutoReply(rule: AutoReplyRule): Result<Unit> {
        val isEdit = rule.id.isNotBlank()
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/autoReplies/${rule.id}"
        return try {
            val uid = requireUserId()
            val cleanTitle = rule.title.trim().take(120)
            val cleanKeywords = rule.keywords.trim().take(300)
            val cleanReply = rule.replyText.trim().take(2000)
            require(cleanTitle.isNotEmpty()) { "عنوان پاسخ خودکار خالی است." }
            require(cleanKeywords.isNotEmpty()) { "حداقل یک کلمه کلیدی وارد کنید." }
            require(cleanReply.isNotEmpty()) { "متن پاسخ خودکار خالی است." }

            if (isEdit) {
                val docRef = userCollection(uid, "autoReplies").document(rule.id)
                docPath = docRef.path
                val updateMap = mutableMapOf<String, Any>(
                    "title" to cleanTitle,
                    "keywords" to cleanKeywords,
                    "matchType" to rule.matchTypeEnum().name,
                    "category" to rule.categoryEnum().name,
                    "replyText" to cleanReply,
                    "active" to rule.active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                rule.paymentLink?.trim()?.take(1000)?.let { if (it.isNotEmpty()) updateMap["paymentLink"] = it }
                rule.photoUrl?.trim()?.take(1000)?.let { if (it.isNotEmpty()) updateMap["photoUrl"] = it }
                docRef.update(updateMap).await()
            } else {
                val docRef = userCollection(uid, "autoReplies").document()
                docPath = docRef.path
                val createMap = mapOf<String, Any?>(
                    "userId" to uid,
                    "title" to cleanTitle,
                    "keywords" to cleanKeywords,
                    "matchType" to rule.matchTypeEnum().name,
                    "category" to rule.categoryEnum().name,
                    "replyText" to cleanReply,
                    "paymentLink" to rule.paymentLink?.trim()?.take(1000)?.ifEmpty { null },
                    "photoUrl" to rule.photoUrl?.trim()?.take(1000)?.ifEmpty { null },
                    "active" to rule.active,
                    "triggerCount" to rule.triggerCount.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isEdit) OperationType.UPDATE else OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun toggleAutoReply(ruleId: String, active: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/autoReplies/$ruleId"
        return try {
            val uid = requireUserId()
            val docRef = userCollection(uid, "autoReplies").document(ruleId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun incrementAutoReplyCount(ruleId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/autoReplies/$ruleId"
        return try {
            val uid = requireUserId()
            val docRef = userCollection(uid, "autoReplies").document(ruleId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "triggerCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteAutoReply(ruleId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/autoReplies/$ruleId"
        return try {
            val uid = requireUserId()
            val docRef = userCollection(uid, "autoReplies").document(ruleId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Payment Links CRUD ---
    override suspend fun createPaymentLink(link: PaymentLink): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/paymentLinks"
        return try {
            val uid = requireUserId()
            val cleanTitle = link.title.trim().take(140)
            require(cleanTitle.isNotEmpty()) { "عنوان فاکتور یا لینک پرداخت خالی است." }
            val docRef = userCollection(uid, "paymentLinks").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "customerName" to link.customerName.trim().take(120),
                "customerChatId" to link.customerChatId.trim().take(64),
                "productName" to link.productName.trim().take(140),
                "amountToman" to link.amountToman.coerceIn(0L, 2_000_000_000L),
                "gatewayType" to link.gatewayEnum().name,
                "url" to link.url.trim().take(1000),
                "trackingCode" to link.trackingCode.trim().take(80),
                "status" to link.statusEnum().name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updatePaymentStatus(linkId: String, status: PaymentStatus): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/paymentLinks/$linkId"
        return try {
            val uid = requireUserId()
            val docRef = userCollection(uid, "paymentLinks").document(linkId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deletePaymentLink(linkId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/paymentLinks/$linkId"
        return try {
            val uid = requireUserId()
            val docRef = userCollection(uid, "paymentLinks").document(linkId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Broadcast Campaigns ---
    override suspend fun logBroadcastCampaign(campaign: BroadcastCampaign): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/broadcasts"
        return try {
            val uid = requireUserId()
            val docRef = userCollection(uid, "broadcasts").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to campaign.title.trim().ifBlank { "ارسال پیام انبوه" }.take(140),
                "messageText" to campaign.messageText.trim().ifBlank { "پیام تصویری" }.take(2500),
                "category" to campaign.category.trim().ifBlank { "ALL" }.take(60),
                "hasPhoto" to campaign.hasPhoto,
                "photoLabel" to campaign.photoLabel.trim().take(300),
                "paymentUrl" to campaign.paymentUrl.trim().take(1000),
                "recipientCount" to campaign.recipientCount.coerceIn(0L, 100_000L),
                "deliveredCount" to campaign.deliveredCount.coerceIn(0L, 100_000L),
                "failedCount" to campaign.failedCount.coerceIn(0L, 100_000L),
                "status" to campaign.statusEnum().name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    // --- Contacts / Bale Channels ---
    override suspend fun addContact(contact: BotContact): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/contacts"
        return try {
            val uid = requireUserId()
            val cleanChatId = contact.chatId.trim().take(64)
            val cleanName = contact.displayName.trim().take(120)
            require(cleanChatId.isNotEmpty()) { "شناسه چت یا آیدی کانال نمی‌تواند خالی باشد." }
            require(cleanName.isNotEmpty()) { "نام مخاطب یا کانال نمی‌تواند خالی باشد." }
            val docRef = userCollection(uid, "contacts").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "chatId" to cleanChatId,
                "displayName" to cleanName,
                "username" to contact.username.trim().take(80),
                "segment" to contact.segmentEnum().name,
                "notes" to contact.notes.trim().take(500),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteContact(contactId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/contacts/$contactId"
        return try {
            val uid = requireUserId()
            val docRef = userCollection(uid, "contacts").document(contactId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // Optional starter templates triggered explicitly by user action
    override suspend fun seedStarterLeatherTemplates(): Result<Unit> {
        return try {
            val starterProducts = listOf(
                LeatherProduct(
                    title = "کیف اداری دست‌دوز چرم گاوی",
                    category = ProductCategory.BAGS_MEN.name,
                    leatherType = LeatherType.COWHIDE.name,
                    priceToman = 6850000L,
                    stockCount = 7L,
                    sizes = "۴۰×۳۰ سانتی‌متر (مناسب لپ‌تاپ ۱۵.۶)",
                    colors = "عسلی کهنه، قهوه‌ای سوخته، مشکی",
                    description = "تولیدشده از چرم گاوی تمام‌رخ (Full-Grain) با یراق برنجی آنتیک، دوخت موم‌زده و گارانتی ۲۴ ماهه چرم و دوخت.",
                    featured = true
                ),
                LeatherProduct(
                    title = "کفش آکسفورد مجلسی چرم طبیعی",
                    category = ProductCategory.SHOES_FORMAL.name,
                    leatherType = LeatherType.COWHIDE.name,
                    priceToman = 5400000L,
                    stockCount = 12L,
                    sizes = "۴۰، ۴۱، ۴۲، ۴۳، ۴۴، ۴۵",
                    colors = "قهوه‌ای گردویی، مشکی",
                    description = "رویه چرم گاوی طبیعی، آستر کامل چرم بزی تنفس‌پذیر و زیره چرم-لاستیک ضدلغزش با کفی طبی.",
                    featured = true
                ),
                LeatherProduct(
                    title = "کیف دوشی کلاسیک زنانه چرم بزی",
                    category = ProductCategory.BAGS_WOMEN.name,
                    leatherType = LeatherType.GOATSKIN.name,
                    priceToman = 4250000L,
                    stockCount = 9L,
                    sizes = "۲۷×۲۰ سانتی‌متر",
                    colors = "عسلی، زرشکی، شتری، مشکی",
                    description = "سبک، نرم و مقاوم؛ چرم بزی میلینگ طبیعی با قفل برنجی کلاسیک و بند دوشی قابل تنظیم.",
                    featured = true
                ),
                LeatherProduct(
                    title = "ست هدیه کیف پول و کمربند چرم شتر",
                    category = ProductCategory.GIFT_SETS.name,
                    leatherType = LeatherType.CAMEL.name,
                    priceToman = 3600000L,
                    stockCount = 15L,
                    sizes = "کمربند ۱۱۰ تا ۱۳۰ سانتی‌متر",
                    colors = "قهوه‌ای فندقی، مشکی",
                    description = "بسته‌بندی لوکس جعبه چوبی همراه با واکس بی‌رنگ هدیه؛ انتخاب عالی برای هدیه رسمی.",
                    featured = false
                )
            )

            val starterRules = listOf(
                AutoReplyRule(
                    title = "اصالت و ضمانت چرم طبیعی",
                    keywords = "اصالت، ضمانت، گارانتی، چرم طبیعی، اصل",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.LEATHER_CARE.name,
                    replyText = "تمامی کیف‌ها و کفش‌های ما از چرم ۱۰۰٪ طبیعی گاوی، بزی و شتر تولید شده و دارای کارت گارانتی ۲۴ ماهه اصالت چرم و دوخت هستند.",
                    active = true,
                    triggerCount = 0L
                ),
                AutoReplyRule(
                    title = "راهنمای انتخاب سایز کفش چرم",
                    keywords = "سایز، اندازه، قالب، کفش، پا",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.SIZING.name,
                    replyText = "قالب کفش‌های چرم طبیعی ما استاندارد است. برای اطمینان، طول کف پا را از پاشنه تا بلندترین انگشت به سانتی‌متر ارسال کنید تا سایز دقیق را اعلام کنیم.",
                    active = true,
                    triggerCount = 0L
                ),
                AutoReplyRule(
                    title = "نحوه سفارش و لینک پرداخت",
                    keywords = "سفارش، خرید، پرداخت، شماره کارت، لینک",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.PAYMENT.name,
                    replyText = "برای ثبت سفارش، نام محصول، رنگ و سایز مورد نظرتان را ارسال کنید تا فاکتور رسمی و لینک پرداخت اختصاصی برایتان در بله ارسال شود.",
                    active = true,
                    triggerCount = 0L
                ),
                AutoReplyRule(
                    title = "روش نگهداری و واکس چرم",
                    keywords = "واکس، نگهداری، شستشو، خیس، لکه",
                    matchType = MatchType.CONTAINS.name,
                    category = RuleCategory.LEATHER_CARE.name,
                    replyText = "برای افزایش عمر چرم طبیعی، ماهی یک‌بار از واکس کرمی بدون سیلیکون استفاده کنید، از تماس مستقیم با الکل و حرارت خودداری کنید و کفش را با قالب چوبی نگهداری نمایید.",
                    active = true,
                    triggerCount = 0L
                )
            )

            starterProducts.forEach { saveProduct(it).getOrThrow() }
            starterRules.forEach { saveAutoReply(it).getOrThrow() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
