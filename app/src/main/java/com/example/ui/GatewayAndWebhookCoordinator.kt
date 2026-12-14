package com.example.ui

import com.example.data.model.BaleBotCommandSpec
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotSettings
import com.example.data.remote.BaleBotService
import com.example.finance.PaymentUrlNormalizer
import com.example.util.SecretMasker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Self-contained payment gateway link probing, Bale command registration,
 * and webhook configuration coordinator extracted from [CharmYarViewModel].
 */
internal class GatewayAndWebhookCoordinator(
    private val scope: CoroutineScope,
    private val botSettingsProvider: () -> BotSettings,
    private val baleService: BaleBotService,
    private val showNotice: (String) -> Unit
) {
    private val _webhookStatus = MutableStateFlow<BaleWebhookStatus?>(null)
    val webhookStatus: StateFlow<BaleWebhookStatus?> = _webhookStatus.asStateFlow()

    fun testGatewayLink(rawUrl: String, onResult: (Boolean, String) -> Unit) {
        scope.launch {
            val normalized = PaymentUrlNormalizer.normalize(rawUrl)
            if (normalized == null) {
                onResult(false, "فرمت لینک نامعتبر است (مثال: zarinp.al/yourshop).")
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = OkHttpClient.Builder()
                        .connectTimeout(8, TimeUnit.SECONDS)
                        .readTimeout(8, TimeUnit.SECONDS)
                        .followRedirects(true)
                        .build()
                    val headReq = Request.Builder()
                        .url(normalized)
                        .head()
                        .header("User-Agent", "CharmYarBot/1.0")
                        .build()
                    client.newCall(headReq).execute().use { resp ->
                        if (resp.code == 405 || resp.code == 403 || resp.code == 501) {
                            val getReq = Request.Builder()
                                .url(normalized)
                                .get()
                                .header("User-Agent", "CharmYarBot/1.0")
                                .build()
                            client.newCall(getReq).execute().use { getResp ->
                                val ok = getResp.code in 200..399
                                ok to if (ok) {
                                    "لینک معتبر و در دسترس است (کد ${getResp.code}) — $normalized"
                                } else {
                                    "پاسخ غیرمنتظره از سرور درگاه (کد ${getResp.code})"
                                }
                            }
                        } else {
                            val ok = resp.code in 200..399
                            ok to if (ok) {
                                "لینک معتبر و در دسترس است (کد ${resp.code}) — $normalized"
                            } else {
                                "پاسخ غیرمنتظره از سرور درگاه (کد ${resp.code})"
                            }
                        }
                    }
                }.getOrElse { err ->
                    false to "خطا در بررسی لینک: ${SecretMasker.safeMessage(err, "عدم دسترسی به سرور درگاه")}"
                }
            }
            onResult(result.first, result.second)
        }
    }

    fun registerDefaultBaleCommands() {
        scope.launch {
            val token = botSettingsProvider().botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را وارد کنید.")
                return@launch
            }
            val commands = listOf(
                BaleBotCommandSpec("start", "شروع و نمایش منوی فروشگاه چرم طبیعی"),
                BaleBotCommandSpec("catalog", "مشاهده کاتالوگ کیف و کفش چرم"),
                BaleBotCommandSpec("sizes", "راهنمای انتخاب سایز کفش و کمربند"),
                BaleBotCommandSpec("care", "اصول نگهداری و واکس چرم طبیعی"),
                BaleBotCommandSpec("pay", "دریافت لینک پرداخت و اقساط"),
                BaleBotCommandSpec("ai", "مشاوره هوشمند خرید چرم طبیعی")
            )
            baleService.setMyCommands(token, commands)
                .onSuccess { showNotice("۶ دستور منوی ربات بله با موفقیت ثبت شد.") }
                .onFailure { showNotice("خطا در ثبت دستورات بله: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun refreshWebhookInfo() {
        scope.launch {
            val token = botSettingsProvider().botToken
            if (token.isBlank()) return@launch
            baleService.getWebhookInfo(token)
                .onSuccess { _webhookStatus.value = it }
                .onFailure { showNotice("خطا در دریافت وضعیت وبهوک: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun updateWebhook(url: String) {
        scope.launch {
            val token = botSettingsProvider().botToken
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
                    showNotice(if (url.isBlank()) "وبهوک حذف شد (حالت دریافت خودکار پیام فعال است)." else "وبهوک بله تنظیم شد.")
                    refreshWebhookInfo()
                }
                .onFailure { showNotice("خطا در تنظیم وبهوک: ${SecretMasker.safeMessage(it)}") }
        }
    }
}
