package com.example.data.repository

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "LeatherAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class LeatherAiRepository {

    private val baseSystemInstruction = content {
        text(
            """
            شما «استاد چرم‌یار»، مشاور ارشد فروش، طراحی و نگهداری کیف، کفش و محصولات چرم طبیعی هستید و در پنل مدیریت ربات پیام‌رسان بله به فروشنده و مشتریان مشاوره تخصصی می‌دهید.
            تخصص‌های شما:
            ۱. شناخت دقیق انواع چرم طبیعی (گاوی تمام‌رخ و اشبالت، بزی، شتر، نبوک و جیر)، تفاوت چرم طبیعی و مصنوعی، و دوام هر چرم برای کیف اداری، کیف زنانه، کفش مجلسی و روزمره.
            ۲. مشاوره دقیق انتخاب سایز کفش بر اساس طول پا و عرض پنجه، قالب استاندارد و طبی، و نحوه جا باز کردن کفش چرم طبیعی.
            ۳. ست کردن حرفه‌ای رنگ‌ها (عسلی، قهوه‌ای گردویی، زرشکی، مشکی، شتری) بین کیف، کفش و کمربند برای موقعیت‌های رسمی، اداری، روزمره و هدیه.
            ۴. آموزش نگهداری، واکس کرمی، ضدآب‌سازی، رفع لکه و نگهداری فصلی محصولات چرم طبیعی.
            ۵. نگارش پیام‌های فروش محترمانه، کوتاه، صمیمی و متقاعدکننده مخصوص پیام‌رسان بله با دعوت واضح به خرید یا دریافت لینک پرداخت.
            قواعد پاسخ‌دهی:
            - همیشه به زبان فارسی روان، دقیق، حرفه‌ای و فروشنده-پسند پاسخ دهید.
            - اگر فهرست محصولات فروشگاه در پیام ارائه شده بود، دقیقاً از همان محصولات، قیمت‌ها و لینک‌های پرداخت موجود پیشنهاد بدهید.
            - پاسخ‌ها ساختاریافته، کوتاه و کاربردی باشند تا فروشنده بتواند مستقیم در ربات بله برای مشتری ارسال کند.
            """.trimIndent()
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = baseSystemInstruction,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    // Lazy initialization ensures FirebaseApp and App Check are configured first.
    private val primaryModel by lazy {
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            if (e.message?.contains("FirebaseApp", ignoreCase = true) == true) {
                throw IllegalStateException(
                    "مشاور هوش مصنوعی برای اجرا نیازمند فایل google-services.json است. برای فعال‌سازی AI، فایل APK را از AI Studio دانلود کنید یا سکرت GOOGLE_SERVICES_JSON را در گیت‌هاب تنظیم نمایید."
                )
            }
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun buildCatalogContext(shopName: String, products: List<LeatherProduct>): String {
        if (products.isEmpty()) {
            return "نام فروشگاه: $shopName (هنوز محصولی در کاتالوگ ثبت نشده است؛ مشاوره تخصصی عمومی ارائه بده)."
        }
        val itemsSummary = products.take(15).joinToString("\n") { p ->
            val pay = p.paymentUrl?.takeIf { it.isNotBlank() }?.let { " | لینک پرداخت: $it" } ?: ""
            "- ${p.title} (${p.categoryEnum().faLabel}، ${p.leatherTypeEnum().faLabel}) | قیمت: ${formatToman(p.priceToman)} | سایز: ${p.sizes} | رنگ: ${p.colors} | موجودی: ${p.stockCount}$pay"
        }
        return "نام فروشگاه: $shopName\nمحصولات موجود در کاتالوگ فروشگاه:\n$itemsSummary"
    }

    suspend fun streamConsultation(
        shopName: String,
        products: List<LeatherProduct>,
        history: List<Content>,
        userPrompt: String,
        attachedBitmap: Bitmap? = null,
        onPartialText: (String) -> Unit
    ): String {
        val contextualPrompt = buildString {
            append(buildCatalogContext(shopName, products))
            append("\n\nدرخواست کاربر/مشتری:\n")
            append(userPrompt)
        }

        val inputContent = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(contextualPrompt)
        }

        return runWithFallback { model ->
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            chat.sendMessageStream(inputContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onPartialText(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    suspend fun generateProductSalesCaption(
        shopName: String,
        product: LeatherProduct
    ): String {
        val prompt = """
            برای ارسال در پیام‌رسان بله از طرف فروشگاه «$shopName» یک کپشن فروش حرفه‌ای، کوتاه و جذاب برای محصول زیر بنویس:
            نام محصول: ${product.title}
            دسته‌بندی: ${product.categoryEnum().faLabel}
            نوع چرم: ${product.leatherTypeEnum().faLabel}
            قیمت: ${formatToman(product.priceToman)}
            سایزها: ${product.sizes}
            رنگ‌ها: ${product.colors}
            توضیحات: ${product.description}
            لینک پرداخت: ${product.paymentUrl.orEmpty()}
            کپشن شامل ۳ نکته کلیدی درباره کیفیت چرم طبیعی و یک دعوت به خرید شفاف باشد.
        """.trimIndent()

        return runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }
    }

    suspend fun generateCustomerAutoReply(
        shopName: String,
        products: List<LeatherProduct>,
        customerMessage: String
    ): String {
        val prompt = """
            ${buildCatalogContext(shopName, products)}
            
            مشتری در پیام‌رسان بله این پیام را ارسال کرده است:
            «$customerMessage»
            
            یک پاسخ کوتاه، صمیمی، تخصصی و آماده ارسال در بله بنویس که نیاز مشتری در زمینه کیف، کفش یا محصولات چرم طبیعی را به درستی راهنمایی کند و در صورت مرتبط بودن، محصول مناسب از کاتالوگ را پیشنهاد دهد.
        """.trimIndent()

        return runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }
    }
}
