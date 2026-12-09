package com.example.data.network

import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

sealed class WebsiteSyncResult {
    data class Success(val products: List<LeatherProduct>) : WebsiteSyncResult()
    data class Error(val messageFa: String) : WebsiteSyncResult()
}

/**
 * Real HTTPS Website / WooCommerce product catalog synchronizer with strict SSRF guards.
 *
 * Supported formats:
 * 1) WooCommerce REST API v3 (e.g. https://shop.example.com/wp-json/wc/v3/products)
 *    with optional Consumer Key / Consumer Secret sent via HTTPS Basic Auth header.
 * 2) Custom JSON endpoints returning either a JSON array `[...]` or `{ "products": [...] }` / `{ "data": [...] }`.
 */
class WebsiteCatalogSyncService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) {

    suspend fun fetchProducts(
        rawUrl: String,
        consumerKey: String = "",
        consumerSecret: String = ""
    ): WebsiteSyncResult = withContext(Dispatchers.IO) {
        val validated = validateExternalHttpsUrl(rawUrl)
            ?: return@withContext WebsiteSyncResult.Error(
                "آدرس API معتبر نیست. فقط آدرس‌های عمومی با پیشوند https:// مجاز هستند (آدرس‌های داخلی و http مسدود هستند)."
            )

        runCatching {
            val requestBuilder = Request.Builder()
                .url(validated)
                .header("Accept", "application/json")
                .header("User-Agent", "Bazoyar-Android/10.0")
                .get()

            if (consumerKey.isNotBlank() && consumerSecret.isNotBlank()) {
                requestBuilder.header("Authorization", Credentials.basic(consumerKey.trim(), consumerSecret.trim()))
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        401, 403 -> "احراز هویت سایت رد شد (${response.code}). کلید API یا دسترسی WooCommerce را بررسی کنید."
                        404 -> "مسیر API محصولات پیدا نشد (404). آدرس اندپوینت (مثل /wp-json/wc/v3/products) را بررسی کنید."
                        else -> "خطای سرور سایت (کد ${response.code})."
                    }
                    return@withContext WebsiteSyncResult.Error(hint)
                }

                val body = response.body ?: return@withContext WebsiteSyncResult.Error("پاسخ سرور خالی بود.")
                val bytes = body.byteStream().use { stream ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = stream.read(chunk)
                        if (read == -1) break
                        total += read
                        if (total > MAX_RESPONSE_BYTES) {
                            return@withContext WebsiteSyncResult.Error("حجم پاسخ API بیش از حد مجاز (۲ مگابایت) است.")
                        }
                        buffer.write(chunk, 0, read)
                    }
                    buffer.toByteArray()
                }

                val jsonText = String(bytes, Charsets.UTF_8).trim()
                val parsed = parseProductsJson(jsonText)
                if (parsed.isEmpty()) {
                    WebsiteSyncResult.Error("محصول معتبری در خروجی JSON این آدرس پیدا نشد.")
                } else {
                    WebsiteSyncResult.Success(parsed)
                }
            }
        }.getOrElse { e ->
            WebsiteSyncResult.Error(
                "خطا در اتصال به API سایت: ${e.javaClass.simpleName}. اتصال اینترنت و آدرس HTTPS را بررسی کنید."
            )
        }
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024 // 2 MB cap
        private const val MAX_IMPORT_PRODUCTS = 200

        /**
         * Validates that a user-supplied API URL uses HTTPS and resolves ONLY to public internet addresses,
         * blocking loopback, private LAN (RFC1918), link-local / cloud metadata (169.254.169.254), and local domains.
         */
        fun validateExternalHttpsUrl(
            rawUrl: String,
            resolveDns: Boolean = true
        ): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank() || trimmed.length > 1024) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase()?.trim()?.trimEnd('.') ?: return null
            if (host.isBlank()) return null

            if (host == "localhost" ||
                host.endsWith(".localhost") ||
                host.endsWith(".local") ||
                host.endsWith(".internal") ||
                host == "metadata.google.internal" ||
                isBlockedIpLiteral(host)
            ) {
                return null
            }

            if (resolveDns) {
                val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull()
                    ?: return null
                if (addresses.isEmpty()) return null
                for (addr in addresses) {
                    if (isPrivateOrReservedAddress(addr)) return null
                }
            }
            return trimmed
        }

        private fun isBlockedIpLiteral(host: String): Boolean {
            val bare = host.removePrefix("[").removeSuffix("]")
            if (bare == "::1" || bare == "0:0:0:0:0:0:0:1" || bare == "0.0.0.0") return true
            if (bare.startsWith("127.") ||
                bare.startsWith("10.") ||
                bare.startsWith("169.254.") ||
                bare.startsWith("192.168.") ||
                bare.startsWith("fc") ||
                bare.startsWith("fd") ||
                bare.startsWith("fe80")
            ) {
                return true
            }
            if (bare.startsWith("172.")) {
                val second = bare.split('.').getOrNull(1)?.toIntOrNull()
                if (second != null && second in 16..31) return true
            }
            return false
        }

        private fun isPrivateOrReservedAddress(addr: InetAddress): Boolean {
            if (addr.isAnyLocalAddress ||
                addr.isLoopbackAddress ||
                addr.isLinkLocalAddress ||
                addr.isSiteLocalAddress ||
                addr.isMulticastAddress
            ) {
                return true
            }
            val raw = addr.address
            if (raw.size == 4) {
                val b0 = raw[0].toInt() and 0xFF
                val b1 = raw[1].toInt() and 0xFF
                // Carrier-grade NAT 100.64.0.0/10 or 0.0.0.0/8
                if (b0 == 0 || (b0 == 100 && b1 in 64..127)) return true
            }
            return false
        }

        fun parseProductsJson(jsonText: String): List<LeatherProduct> {
            val array: JSONArray = when {
                jsonText.startsWith("[") -> JSONArray(jsonText)
                jsonText.startsWith("{") -> {
                    val root = JSONObject(jsonText)
                    root.optJSONArray("products")
                        ?: root.optJSONArray("data")
                        ?: root.optJSONArray("items")
                        ?: return emptyList()
                }
                else -> return emptyList()
            }

            val results = mutableListOf<LeatherProduct>()
            val limit = minOf(array.length(), MAX_IMPORT_PRODUCTS)
            for (i in 0 until limit) {
                val obj = array.optJSONObject(i) ?: continue
                val title = obj.optString("name").ifBlank { obj.optString("title") }.trim()
                if (title.isBlank()) continue

                val externalId = obj.opt("id")?.toString()?.replace(Regex("[^a-zA-Z0-9_-]"), "").orEmpty()
                val stableId = if (externalId.isNotBlank()) "web_$externalId" else "web_item_$i"

                val priceRaw = obj.optString("price")
                    .ifBlank { obj.optString("regular_price") }
                    .ifBlank { obj.optString("priceToman") }
                val priceToman = priceRaw.filter { it.isDigit() }.toLongOrNull() ?: 0L

                val stock = when {
                    obj.has("stock_quantity") && !obj.isNull("stock_quantity") -> obj.optLong("stock_quantity", 1L)
                    obj.has("stockCount") -> obj.optLong("stockCount", 1L)
                    obj.has("stock") -> obj.optLong("stock", 1L)
                    obj.optString("stock_status").equals("outofstock", ignoreCase = true) -> 0L
                    else -> 5L
                }.coerceAtLeast(0L)

                val rawDesc = obj.optString("short_description")
                    .ifBlank { obj.optString("description") }
                    .replace(Regex("<[^>]*>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(1200)

                val imageUrl = extractFirstImageUrl(obj)
                val paymentUrl = obj.optString("permalink")
                    .ifBlank { obj.optString("paymentUrl") }
                    .trim()
                    .takeIf { it.startsWith("https://", ignoreCase = true) }

                val categoryHint = buildString {
                    append(title).append(' ')
                    append(obj.optString("category")).append(' ')
                    val cats = obj.optJSONArray("categories")
                    if (cats != null) {
                        for (c in 0 until cats.length()) {
                            append(cats.optJSONObject(c)?.optString("name").orEmpty()).append(' ')
                        }
                    }
                }

                results.add(
                    LeatherProduct(
                        id = stableId,
                        title = title.take(120),
                        category = inferCategory(categoryHint).name,
                        leatherType = inferLeatherType("$title $rawDesc").name,
                        priceToman = priceToman,
                        stockCount = stock,
                        sizes = obj.optString("sizes").ifBlank { "استاندارد" }.take(120),
                        colors = obj.optString("colors").ifBlank { "مشکی، عسلی" }.take(120),
                        description = rawDesc,
                        imageUrl = imageUrl,
                        paymentUrl = paymentUrl,
                        featured = obj.optBoolean("featured", false)
                    )
                )
            }
            return results
        }

        private fun extractFirstImageUrl(obj: JSONObject): String? {
            val direct = obj.optString("imageUrl")
                .ifBlank { obj.optString("image") }
                .trim()
            if (direct.startsWith("https://", ignoreCase = true)) return direct

            val images = obj.optJSONArray("images")
            if (images != null && images.length() > 0) {
                val first = images.opt(0)
                val src = when (first) {
                    is JSONObject -> first.optString("src").ifBlank { first.optString("url") }
                    is String -> first
                    else -> ""
                }.trim()
                if (src.startsWith("https://", ignoreCase = true)) return src
            }
            return null
        }

        private fun inferCategory(hint: String): ProductCategory = when {
            hint.contains("کیف پول") || hint.contains("جاکارتی") -> ProductCategory.WALLETS
            hint.contains("کمربند") -> ProductCategory.BELTS
            hint.contains("هدیه") || hint.contains("ست") -> ProductCategory.GIFT_SETS
            hint.contains("واکس") || hint.contains("مراقبت") -> ProductCategory.CARE
            hint.contains("مجلسی") || hint.contains("آکسفورد") || hint.contains("کالج") -> ProductCategory.SHOES_FORMAL
            hint.contains("کفش") || hint.contains("بوت") || hint.contains("کتانی") -> ProductCategory.SHOES_CASUAL
            hint.contains("زنانه") || hint.contains("دوشی") -> ProductCategory.BAGS_WOMEN
            else -> ProductCategory.BAGS_MEN
        }

        private fun inferLeatherType(hint: String): LeatherType = when {
            hint.contains("بزی") -> LeatherType.GOATSKIN
            hint.contains("شتری") || hint.contains("شتر") -> LeatherType.CAMEL
            hint.contains("نبوک") -> LeatherType.NUBUCK
            hint.contains("جیر") -> LeatherType.SUEDE
            else -> LeatherType.COWHIDE
        }
    }
}
