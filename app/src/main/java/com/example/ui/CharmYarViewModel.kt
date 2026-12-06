package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.HtmlExporter
import com.example.data.model.AutoReplyRule
import com.example.data.model.BaleBotCommandSpec
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.BroadcastCampaign
import com.example.data.model.BroadcastStatus
import com.example.data.model.ContactSegment
import com.example.data.model.GatewayType
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.MatchType
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.RuleCategory
import com.example.data.model.formatToman
import com.example.data.remote.BaleBotService
import com.example.data.repository.LeatherAiRepository
import com.example.data.repository.ShopDataSource
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "CharmYarViewModel"

sealed interface DataState<out T> {
    data object Loading : DataState<Nothing>
    data class Success<T>(val data: T) : DataState<T>
    data class Error(val message: String) : DataState<Nothing>
}

data class AiChatMessage(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val hasImage: Boolean = false,
    val isError: Boolean = false
)

sealed interface AiStreamState {
    data object Idle : AiStreamState
    data object Loading : AiStreamState
    data class Streaming(val partialText: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

data class BroadcastProgress(
    val running: Boolean = false,
    val total: Int = 0,
    val sent: Int = 0,
    val failed: Int = 0
)

class CharmYarViewModel(
    private val appContext: Context,
    private val shopRepository: ShopDataSource,
    private val aiRepository: LeatherAiRepository,
    private val baleService: BaleBotService,
    private val preferencesRepository: BotPreferencesRepository
) : ViewModel() {

    private fun <T> Flow<List<T>>.toDataState(fallbackMessage: String): StateFlow<DataState<List<T>>> =
        map<List<T>, DataState<List<T>>> { DataState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                emit(DataState.Error(root.message ?: fallbackMessage))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DataState.Loading
            )

    val productsState: StateFlow<DataState<List<LeatherProduct>>> =
        shopRepository.observeProducts().toDataState("خطا در دریافت محصولات")

    val autoRepliesState: StateFlow<DataState<List<AutoReplyRule>>> =
        shopRepository.observeAutoReplies().toDataState("خطا در دریافت پاسخ‌های خودکار")

    val paymentLinksState: StateFlow<DataState<List<PaymentLink>>> =
        shopRepository.observePaymentLinks().toDataState("خطا در دریافت لینک‌های پرداخت")

    val broadcastsState: StateFlow<DataState<List<BroadcastCampaign>>> =
        shopRepository.observeBroadcasts().toDataState("خطا در دریافت گزارش پیام‌های انبوه")

    val contactsState: StateFlow<DataState<List<BotContact>>> =
        shopRepository.observeContacts().toDataState("خطا در دریافت لیست مخاطبین")

    val botSettings: StateFlow<BotSettings> = preferencesRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = BotSettings()
        )

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _incomingMessages = MutableStateFlow<List<IncomingBaleMessage>>(emptyList())
    val incomingMessages: StateFlow<List<IncomingBaleMessage>> = _incomingMessages.asStateFlow()

    private val _isFetchingUpdates = MutableStateFlow(false)
    val isFetchingUpdates: StateFlow<Boolean> = _isFetchingUpdates.asStateFlow()

    private val _webhookStatus = MutableStateFlow<BaleWebhookStatus?>(null)
    val webhookStatus: StateFlow<BaleWebhookStatus?> = _webhookStatus.asStateFlow()

    private val _broadcastProgress = MutableStateFlow(BroadcastProgress())
    val broadcastProgress: StateFlow<BroadcastProgress> = _broadcastProgress.asStateFlow()

    private val _aiMessages = MutableStateFlow<List<AiChatMessage>>(
        listOf(
            AiChatMessage(
                id = "welcome",
                fromUser = false,
                text = "سلام! من «استاد چرم‌یار» مشاور هوشمند فروش کیف، کفش و محصولات چرم طبیعی هستم. درباره تشخیص اصالت چرم گاوی/بزی/شتر، سایزبندی کفش، ست رنگ، نگهداری یا نوشتن پاسخ فروش برای مشتریان بله بپرسید — حتی می‌توانید عکس محصول مشتری را هم بفرستید!"
            )
        )
    )
    val aiMessages: StateFlow<List<AiChatMessage>> = _aiMessages.asStateFlow()

    private val _aiStreamState = MutableStateFlow<AiStreamState>(AiStreamState.Idle)
    val aiStreamState: StateFlow<AiStreamState> = _aiStreamState.asStateFlow()

    private val _generatedCaption = MutableStateFlow<String?>(null)
    val generatedCaption: StateFlow<String?> = _generatedCaption.asStateFlow()

    private val _isBusyAction = MutableStateFlow(false)
    val isBusyAction: StateFlow<Boolean> = _isBusyAction.asStateFlow()

    private val aiHistory = mutableListOf<Content>()
    private var lastUpdateOffset: Long? = null

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun clearGeneratedCaption() {
        _generatedCaption.value = null
    }

    private fun showNotice(msg: String) {
        _snackbarMessage.value = msg
    }

    private fun currentProducts(): List<LeatherProduct> =
        (productsState.value as? DataState.Success)?.data.orEmpty()

    private fun currentAutoReplies(): List<AutoReplyRule> =
        (autoRepliesState.value as? DataState.Success)?.data.orEmpty()

    private fun currentPaymentLinks(): List<PaymentLink> =
        (paymentLinksState.value as? DataState.Success)?.data.orEmpty()

    private fun currentBroadcasts(): List<BroadcastCampaign> =
        (broadcastsState.value as? DataState.Success)?.data.orEmpty()

    private fun currentContacts(): List<BotContact> =
        (contactsState.value as? DataState.Success)?.data.orEmpty()

    // --- Products ---
    fun saveProduct(product: LeatherProduct) {
        viewModelScope.launch {
            shopRepository.saveProduct(product)
                .onSuccess { showNotice("محصول با موفقیت در کاتالوگ ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره محصول: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun deleteProduct(productId: String) {
        viewModelScope.launch {
            shopRepository.deleteProduct(productId)
                .onSuccess { showNotice("محصول از کاتالوگ حذف شد.") }
                .onFailure { showNotice("خطا در حذف محصول: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun seedStarterTemplates() {
        viewModelScope.launch {
            _isBusyAction.value = true
            shopRepository.seedStarterLeatherTemplates()
                .onSuccess { showNotice("کاتالوگ نمونه کیف و کفش چرم و ۴ قانون پاسخ خودکار بارگذاری شد.") }
                .onFailure { showNotice("خطا در بارگذاری نمونه: ${it.localizedMessage ?: "نامشخص"}") }
            _isBusyAction.value = false
        }
    }

    fun generateCaptionForProduct(product: LeatherProduct) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val caption = aiRepository.generateProductSalesCaption(
                    shopName = botSettings.value.shopName,
                    product = product
                )
                if (caption.isNotBlank()) {
                    _generatedCaption.value = caption
                } else {
                    showNotice("پاسخی از هوش مصنوعی دریافت نشد.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Caption generation timed out", e)
                showNotice("زمان تولید کپشن به پایان رسید؛ لطفاً دوباره تلاش کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Caption generation failed", e)
                showNotice("خطا در تولید کپشن هوش مصنوعی: ${e.localizedMessage ?: "نامشخص"}")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun sendProductCardToBale(product: LeatherProduct, chatId: String) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات ربات وارد کنید.")
                return@launch
            }
            val caption = buildString {
                append("👜 ${product.title}\n")
                append("دسته: ${product.categoryEnum().faLabel} | جنس: ${product.leatherTypeEnum().faLabel}\n")
                append("💰 قیمت: ${formatToman(product.priceToman)}\n")
                if (product.sizes.isNotBlank()) append("📏 سایز: ${product.sizes}\n")
                if (product.colors.isNotBlank()) append("🎨 رنگ: ${product.colors}\n")
                if (product.description.isNotBlank()) append("\n${product.description}")
            }
            val payUrl = product.paymentUrl?.takeIf { it.isNotBlank() }
            val result = if (!product.imageUrl.isNullOrBlank()) {
                baleService.sendPhotoByUrl(
                    token = token,
                    chatId = chatId,
                    photoUrl = product.imageUrl,
                    caption = caption,
                    inlineButtonText = if (payUrl != null) "💳 خرید و پرداخت آنلاین" else null,
                    inlineButtonUrl = payUrl
                )
            } else {
                baleService.sendMessage(
                    token = token,
                    chatId = chatId,
                    text = caption,
                    inlineButtonText = if (payUrl != null) "💳 خرید و پرداخت آنلاین" else null,
                    inlineButtonUrl = payUrl
                )
            }
            result
                .onSuccess { showNotice("کارت محصول با موفقیت به چت $chatId در بله ارسال شد.") }
                .onFailure { showNotice("خطا در ارسال به بله: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    // --- Auto-Replies ---
    fun saveAutoReply(rule: AutoReplyRule) {
        viewModelScope.launch {
            shopRepository.saveAutoReply(rule)
                .onSuccess { showNotice("قانون پاسخ خودکار ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره قانون: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun toggleAutoReply(ruleId: String, active: Boolean) {
        viewModelScope.launch {
            shopRepository.toggleAutoReply(ruleId, active)
                .onFailure { showNotice("خطا در تغییر وضعیت: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun deleteAutoReply(ruleId: String) {
        viewModelScope.launch {
            shopRepository.deleteAutoReply(ruleId)
                .onSuccess { showNotice("قانون پاسخ خودکار حذف شد.") }
                .onFailure { showNotice("خطا در حذف قانون: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun testAutoReplyInput(sampleCustomerMessage: String): AutoReplyRule? {
        val matched = currentAutoReplies().firstOrNull { it.matchesInput(sampleCustomerMessage) }
        if (matched != null) {
            viewModelScope.launch {
                shopRepository.incrementAutoReplyCount(matched.id)
            }
        }
        return matched
    }

    // --- Payment Links & Bale Invoices ---
    fun createPaymentLink(link: PaymentLink) {
        viewModelScope.launch {
            shopRepository.createPaymentLink(link)
                .onSuccess { showNotice("لینک پرداخت و فاکتور ثبت شد.") }
                .onFailure { showNotice("خطا در ثبت لینک پرداخت: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun markPaymentStatus(linkId: String, status: PaymentStatus) {
        viewModelScope.launch {
            shopRepository.updatePaymentStatus(linkId, status)
                .onSuccess { showNotice("وضعیت پرداخت به «${status.faLabel}» تغییر کرد.") }
                .onFailure { showNotice("خطا در تغییر وضعیت پرداخت: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun deletePaymentLink(linkId: String) {
        viewModelScope.launch {
            shopRepository.deletePaymentLink(linkId)
                .onSuccess { showNotice("رکورد لینک پرداخت حذف شد.") }
                .onFailure { showNotice("خطا در حذف: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun sendPaymentToBale(link: PaymentLink) {
        viewModelScope.launch {
            val settings = botSettings.value
            if (settings.botToken.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات وارد کنید.")
                return@launch
            }
            if (link.customerChatId.isBlank()) {
                showNotice("شناسه چت بله مشتری برای این فاکتور ثبت نشده است.")
                return@launch
            }
            _isBusyAction.value = true
            val result = if (link.gatewayEnum() == GatewayType.BALE_INVOICE && settings.paymentProviderToken.isNotBlank()) {
                baleService.sendInvoice(
                    token = settings.botToken,
                    chatId = link.customerChatId,
                    title = link.title,
                    description = "محصول: ${link.productName.ifBlank { link.title }} | کد پیگیری: ${link.trackingCode}",
                    payload = link.trackingCode.ifBlank { link.id },
                    providerToken = settings.paymentProviderToken,
                    amountToman = link.amountToman
                )
            } else {
                val message = buildString {
                    append("🧾 فاکتور سفارش — ${settings.shopName}\n")
                    append("عنوان: ${link.title}\n")
                    if (link.productName.isNotBlank()) append("محصول: ${link.productName}\n")
                    append("مبلغ قابل پرداخت: ${formatToman(link.amountToman)}\n")
                    if (link.trackingCode.isNotBlank()) append("کد پیگیری: ${link.trackingCode}\n")
                    if (link.url.isNotBlank()) append("\nروش پرداخت (${link.gatewayEnum().faLabel}):\n${link.url}")
                }
                val isHttpUrl = link.url.startsWith("http://") || link.url.startsWith("https://")
                baleService.sendMessage(
                    token = settings.botToken,
                    chatId = link.customerChatId,
                    text = message,
                    inlineButtonText = if (isHttpUrl) "💳 پرداخت آنلاین فاکتور" else null,
                    inlineButtonUrl = if (isHttpUrl) link.url else null
                )
            }
            _isBusyAction.value = false
            result
                .onSuccess { showNotice("فاکتور و لینک پرداخت در بله برای مشتری ارسال شد.") }
                .onFailure { showNotice("خطا در ارسال فاکتور به بله: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    // --- Contacts & Broadcasts & Send/Receive Photos ---
    fun addContact(contact: BotContact) {
        viewModelScope.launch {
            shopRepository.addContact(contact)
                .onSuccess { showNotice("مخاطب/کانال بله ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره مخاطب: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun deleteContact(contactId: String) {
        viewModelScope.launch {
            shopRepository.deleteContact(contactId)
                .onSuccess { showNotice("مخاطب حذف شد.") }
                .onFailure { showNotice("خطا در حذف مخاطب: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun checkChannelMembersCount(chatId: String) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را تنظیم کنید.")
                return@launch
            }
            baleService.getChatMembersCount(token, chatId)
                .onSuccess { count -> showNotice("تعداد اعضای $chatId در بله: $count نفر") }
                .onFailure { showNotice("خطا در استعلام اعضا: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun launchBroadcast(
        title: String,
        messageText: String,
        segmentFilter: ContactSegment?,
        extraChatIdsRaw: String,
        selectedPhotoUri: Uri?,
        photoUrlFallback: String,
        paymentUrl: String
    ) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("برای ارسال پیام انبوه واقعی در بله، ابتدا توکن ربات را در تنظیمات وارد کنید.")
                return@launch
            }

            val savedIds = currentContacts()
                .filter { segmentFilter == null || it.segmentEnum() == segmentFilter }
                .map { it.chatId.trim() }
            val extraIds = extraChatIdsRaw.split(",", "،", "\n", " ")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val recipients = (savedIds + extraIds).distinct()

            if (recipients.isEmpty()) {
                showNotice("هیچ شناسه چت یا مخاطبی برای ارسال انبوه انتخاب نشده است.")
                return@launch
            }

            _broadcastProgress.value = BroadcastProgress(running = true, total = recipients.size, sent = 0, failed = 0)
            var delivered = 0
            var failed = 0
            val buttonUrl = paymentUrl.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val buttonLabel = if (buttonUrl != null) "💳 مشاهده و پرداخت" else null

            for ((index, chatId) in recipients.withIndex()) {
                val res = when {
                    selectedPhotoUri != null -> baleService.sendPhotoByUri(
                        context = appContext,
                        token = token,
                        chatId = chatId,
                        photoUri = selectedPhotoUri,
                        caption = messageText,
                        inlineButtonText = buttonLabel,
                        inlineButtonUrl = buttonUrl
                    )
                    photoUrlFallback.isNotBlank() -> baleService.sendPhotoByUrl(
                        token = token,
                        chatId = chatId,
                        photoUrl = photoUrlFallback,
                        caption = messageText,
                        inlineButtonText = buttonLabel,
                        inlineButtonUrl = buttonUrl
                    )
                    else -> baleService.sendMessage(
                        token = token,
                        chatId = chatId,
                        text = messageText,
                        inlineButtonText = buttonLabel,
                        inlineButtonUrl = buttonUrl
                    )
                }
                if (res.isSuccess) delivered++ else failed++
                _broadcastProgress.value = BroadcastProgress(
                    running = true,
                    total = recipients.size,
                    sent = delivered,
                    failed = failed
                )
                // Respect Bale Bot API rate limit between bulk dispatches
                if (index < recipients.lastIndex) {
                    delay(400L)
                }
            }

            _broadcastProgress.value = BroadcastProgress(
                running = false,
                total = recipients.size,
                sent = delivered,
                failed = failed
            )

            val finalStatus = when {
                delivered == recipients.size -> BroadcastStatus.SENT
                delivered > 0 -> BroadcastStatus.PARTIAL
                else -> BroadcastStatus.FAILED
            }

            shopRepository.logBroadcastCampaign(
                BroadcastCampaign(
                    title = title.ifBlank { "کمپین پیام انبوه بله" },
                    messageText = messageText.ifBlank { "ارسال تصویر محصول" },
                    category = segmentFilter?.faLabel ?: "همه مخاطبین",
                    hasPhoto = selectedPhotoUri != null || photoUrlFallback.isNotBlank(),
                    photoLabel = selectedPhotoUri?.lastPathSegment ?: photoUrlFallback.take(120),
                    paymentUrl = paymentUrl.trim(),
                    recipientCount = recipients.size.toLong(),
                    deliveredCount = delivered.toLong(),
                    failedCount = failed.toLong(),
                    status = finalStatus.name
                )
            )
            showNotice("ارسال انبوه پایان یافت: $delivered موفق، $failed ناموفق.")
        }
    }

    fun fetchBaleUpdates(autoRespondMatches: Boolean = false) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات ربات وارد کنید.")
                return@launch
            }
            _isFetchingUpdates.value = true
            baleService.getUpdates(token = token, offset = lastUpdateOffset)
                .onSuccess { updates ->
                    if (updates.isNotEmpty()) {
                        lastUpdateOffset = updates.maxOf { it.updateId } + 1L
                    }
                    val rules = currentAutoReplies()
                    val processed = updates.map { incoming ->
                        val matchedRule = rules.firstOrNull { it.matchesInput(incoming.text) }
                        var replied = false
                        if (autoRespondMatches && matchedRule != null) {
                            val sendRes = baleService.sendMessage(
                                token = token,
                                chatId = incoming.chatId,
                                text = matchedRule.replyText,
                                inlineButtonText = if (!matchedRule.paymentLink.isNullOrBlank()) "💳 لینک پرداخت" else null,
                                inlineButtonUrl = matchedRule.paymentLink
                            )
                            if (sendRes.isSuccess) {
                                replied = true
                                shopRepository.incrementAutoReplyCount(matchedRule.id)
                            }
                        }
                        incoming.copy(
                            matchedRuleTitle = matchedRule?.title,
                            autoReplied = replied
                        )
                    }
                    _incomingMessages.value = (processed + _incomingMessages.value)
                        .distinctBy { "${it.chatId}_${it.messageId}" }
                        .take(50)
                    showNotice(
                        if (updates.isEmpty()) "پیام یا عکس جدیدی در صف ربات بله نبود."
                        else "${updates.size} پیام/عکس جدید از بله دریافت شد."
                    )
                }
                .onFailure {
                    showNotice("خطا در دریافت پیام‌های بله: ${it.localizedMessage ?: "نامشخص"}")
                }
            _isFetchingUpdates.value = false
        }
    }

    fun replyToBaleMessage(
        chatId: String,
        replyText: String,
        photoUri: Uri? = null,
        matchedRuleId: String? = null
    ) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("توکن ربات بله تنظیم نشده است.")
                return@launch
            }
            val result = if (photoUri != null) {
                baleService.sendPhotoByUri(appContext, token, chatId, photoUri, replyText)
            } else {
                baleService.sendMessage(token, chatId, replyText)
            }
            result
                .onSuccess {
                    if (!matchedRuleId.isNullOrBlank()) {
                        shopRepository.incrementAutoReplyCount(matchedRuleId)
                    }
                    showNotice("پاسخ با موفقیت به مشتری در بله ارسال شد.")
                }
                .onFailure { showNotice("خطا در ارسال پاسخ: ${it.localizedMessage ?: "نامشخص"}") }
        }
    }

    fun generateAndSendAiReplyToCustomer(incoming: IncomingBaleMessage) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را تنظیم کنید.")
                return@launch
            }
            _isBusyAction.value = true
            try {
                val aiReply = aiRepository.generateCustomerAutoReply(
                    shopName = botSettings.value.shopName,
                    products = currentProducts(),
                    customerMessage = incoming.text
                )
                if (aiReply.isBlank()) {
                    showNotice("پاسخ هوش مصنوعی خالی بود.")
                } else {
                    baleService.sendMessage(token, incoming.chatId, aiReply)
                        .onSuccess { showNotice("پاسخ هوشمند مشاور چرم برای ${incoming.senderName} ارسال شد.") }
                        .onFailure { showNotice("پاسخ ساخته شد اما ارسال در بله ناموفق بود: ${it.localizedMessage}") }
                }
            } catch (e: TimeoutCancellationException) {
                showNotice("زمان پاسخگویی هوش مصنوعی تمام شد؛ دوباره تلاش کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI reply to customer failed", e)
                showNotice("خطا در تولید پاسخ هوش مصنوعی: ${e.localizedMessage ?: "نامشخص"}")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    // --- Bot Settings & Bale Management ---
    fun saveBotSettings(settings: BotSettings, verifyWithBale: Boolean) {
        viewModelScope.launch {
            preferencesRepository.saveSettings(settings)
            if (verifyWithBale && settings.botToken.isNotBlank()) {
                _isBusyAction.value = true
                baleService.getMe(settings.botToken)
                    .onSuccess { profile ->
                        preferencesRepository.saveSettings(
                            settings.copy(
                                botUsername = "@${profile.username}",
                                botDisplayName = profile.firstName
                            )
                        )
                        showNotice("اتصال به ربات بله @${profile.username} تأیید شد!")
                    }
                    .onFailure {
                        showNotice("تنظیمات ذخیره شد، اما تأیید توکن بله ناموفق بود: ${it.localizedMessage}")
                    }
                _isBusyAction.value = false
            } else {
                showNotice("تنظیمات ربات و فروشگاه ذخیره شد.")
            }
        }
    }

    fun registerDefaultBaleCommands() {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را وارد کنید.")
                return@launch
            }
            val commands = listOf(
                BaleBotCommandSpec("start", "شروع و نمایش منوی فروشگاه چرم طبیعی"),
                BaleBotCommandSpec("catalog", "مشاهده کاتالوگ کیف و کفش چرم"),
                BaleBotCommandSpec("sizes", "راهنمای انتخاب سایز کفش و کمربند"),
                BaleBotCommandSpec("care", "اصول نگهداری و واکس چرم طبیعی"),
                BaleBotCommandSpec("pay", "دریافت لینک پرداخت و پیگیری سفارش"),
                BaleBotCommandSpec("ai", "مشاوره هوشمند خرید چرم طبیعی")
            )
            baleService.setMyCommands(token, commands)
                .onSuccess { showNotice("۶ دستور منوی ربات بله با موفقیت ثبت شد.") }
                .onFailure { showNotice("خطا در ثبت دستورات بله: ${it.localizedMessage}") }
        }
    }

    fun refreshWebhookInfo() {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) return@launch
            baleService.getWebhookInfo(token)
                .onSuccess { _webhookStatus.value = it }
                .onFailure { showNotice("خطا در دریافت وضعیت وبهوک: ${it.localizedMessage}") }
        }
    }

    fun updateWebhook(url: String) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را وارد کنید.")
                return@launch
            }
            val result = if (url.isBlank()) {
                baleService.deleteWebhook(token)
            } else {
                baleService.setWebhook(token, url)
            }
            result
                .onSuccess {
                    showNotice(if (url.isBlank()) "وبهوک حذف شد (حالت getUpdates فعال است)." else "وبهوک بله تنظیم شد.")
                    refreshWebhookInfo()
                }
                .onFailure { showNotice("خطا در تنظیم وبهوک: ${it.localizedMessage}") }
        }
    }

    // --- AI Leather Sales Consultant ---
    private suspend fun decodeScaledBitmap(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 1024) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode attached image", e)
            null
        }
    }

    fun sendAiConsultationMessage(prompt: String, attachedImageUri: Uri? = null) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty() && attachedImageUri == null) return
        val finalPrompt = cleanPrompt.ifEmpty {
            "این تصویر محصول چرمی را بررسی کن، نوع چرم و کاربرد مناسب آن را بگو و پیشنهاد ست یا نگهداری حرفه‌ای ارائه بده."
        }

        val userMsgId = "u_${System.currentTimeMillis()}"
        _aiMessages.value = _aiMessages.value + AiChatMessage(
            id = userMsgId,
            fromUser = true,
            text = finalPrompt,
            hasImage = attachedImageUri != null
        )

        viewModelScope.launch {
            _aiStreamState.value = AiStreamState.Loading
            try {
                val bitmap = attachedImageUri?.let { decodeScaledBitmap(it) }
                val replyText = aiRepository.streamConsultation(
                    shopName = botSettings.value.shopName,
                    products = currentProducts(),
                    history = aiHistory.toList(),
                    userPrompt = finalPrompt,
                    attachedBitmap = bitmap,
                    onPartialText = { partial ->
                        _aiStreamState.value = AiStreamState.Streaming(partial)
                    }
                )
                if (replyText.isNotBlank()) {
                    aiHistory.add(content("user") { text(finalPrompt) })
                    aiHistory.add(content("model") { text(replyText) })
                    if (aiHistory.size > 12) {
                        repeat(2) { aiHistory.removeAt(0) }
                    }
                    _aiMessages.value = _aiMessages.value + AiChatMessage(
                        id = "m_${System.currentTimeMillis()}",
                        fromUser = false,
                        text = replyText
                    )
                    _aiStreamState.value = AiStreamState.Idle
                } else {
                    _aiStreamState.value = AiStreamState.Error("مدل هوش مصنوعی پاسخ خالی برگرداند.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI consultation timed out", e)
                _aiStreamState.value = AiStreamState.Error("زمان پاسخگویی به پایان رسید. لطفاً دوباره امتحان کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI consultation failed", e)
                _aiStreamState.value = AiStreamState.Error(
                    e.localizedMessage ?: "خطا در ارتباط با مشاور هوش مصنوعی."
                )
            }
        }
    }

    fun saveAiResponseAsAutoReply(title: String, keywords: String, replyText: String) {
        saveAutoReply(
            AutoReplyRule(
                title = title.ifBlank { "پاسخ هوشمند مشاور چرم" },
                keywords = keywords.ifBlank { "مشاوره، چرم طبیعی" },
                matchType = MatchType.CONTAINS.name,
                category = RuleCategory.SALES.name,
                replyText = replyText.take(1950),
                active = true,
                triggerCount = 0L
            )
        )
    }

    fun clearAiChat() {
        aiHistory.clear()
        _aiStreamState.value = AiStreamState.Idle
        _aiMessages.value = listOf(
            AiChatMessage(
                id = "welcome_reset",
                fromUser = false,
                text = "گفتگوی جدید با «استاد چرم‌یار» آغاز شد. چطور می‌توانم در فروش کیف، کفش و محصولات چرم طبیعی به شما کمک کنم؟"
            )
        )
    }

    // --- HTML Export ---
    fun buildHtmlReport(): String {
        return HtmlExporter.generateDashboardHtml(
            settings = botSettings.value,
            products = currentProducts(),
            autoReplies = currentAutoReplies(),
            paymentLinks = currentPaymentLinks(),
            broadcasts = currentBroadcasts()
        )
    }
}
