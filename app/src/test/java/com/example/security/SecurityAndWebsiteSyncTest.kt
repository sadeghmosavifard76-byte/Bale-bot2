package com.example.security

import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.model.ProductCategory
import com.example.data.network.WebsiteCatalogSyncService
import com.example.util.HtmlExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndWebsiteSyncTest {

    @Test
    fun htmlExporter_safeHttpsUrl_blocksUnsafeSchemesAndAllowsHttps() {
        assertNull(HtmlExporter.safeHttpsUrl("javascript:alert(1)"))
        assertNull(HtmlExporter.safeHttpsUrl("JAVASCRIPT:alert(document.cookie)"))
        assertNull(HtmlExporter.safeHttpsUrl("data:text/html,<script>alert(1)</script>"))
        assertNull(HtmlExporter.safeHttpsUrl("file:///etc/passwd"))
        assertNull(HtmlExporter.safeHttpsUrl("http://shop.example.com/pay"))
        assertNull(HtmlExporter.safeHttpsUrl("https://"))
        assertNull(HtmlExporter.safeHttpsUrl("   "))

        assertEquals(
            "https://shop.example.com/pay?id=12",
            HtmlExporter.safeHttpsUrl("  https://shop.example.com/pay?id=12  ")
        )
    }

    @Test
    fun htmlExporter_generateDashboardHtml_omitsMaliciousPaymentUrlsAndEscapesHtml() {
        val maliciousProduct = LeatherProduct(
            id = "p1",
            title = "کیف <script>alert(1)</script>",
            priceToman = 1_500_000L,
            paymentUrl = "javascript:alert('xss')"
        )
        val safeProduct = LeatherProduct(
            id = "p2",
            title = "کفش چرم گاوی",
            priceToman = 2_400_000L,
            paymentUrl = "https://pay.example.ir/order/42"
        )

        val html = HtmlExporter.generateDashboardHtml(
            settings = BotSettings(shopName = "بازویار <b>تست</b>"),
            products = listOf(maliciousProduct, safeProduct),
            autoReplies = emptyList(),
            paymentLinks = emptyList(),
            broadcasts = emptyList()
        )

        assertFalse(html.contains("javascript:alert"))
        assertFalse(html.contains("<script>alert(1)</script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertTrue(html.contains("""href="https://pay.example.ir/order/42""""))
        assertTrue(html.contains("""rel="noopener noreferrer""""))
    }

    @Test
    fun websiteSync_validateExternalHttpsUrl_blocksSsrfAndCleartextTargets() {
        val blocked = listOf(
            "http://shop.example.ir/wp-json/wc/v3/products",
            "https://localhost/wp-json/wc/v3/products",
            "https://127.0.0.1/api/products",
            "https://[::1]/api/products",
            "https://10.0.0.5/products",
            "https://192.168.1.10/products",
            "https://172.16.0.1/products",
            "https://169.254.169.254/latest/meta-data/",
            "https://metadata.google.internal/computeMetadata/v1/",
            "https://printer.local/products",
            "file:///etc/hosts"
        )
        blocked.forEach { url ->
            assertNull(
                "Expected URL to be blocked: $url",
                WebsiteCatalogSyncService.validateExternalHttpsUrl(url, resolveDns = false)
            )
        }

        val allowed = WebsiteCatalogSyncService.validateExternalHttpsUrl(
            "https://shop.bazoyar.ir/wp-json/wc/v3/products",
            resolveDns = false
        )
        assertNotNull(allowed)
        assertEquals("https://shop.bazoyar.ir/wp-json/wc/v3/products", allowed)
    }

    @Test
    fun websiteSync_parseProductsJson_supportsWooCommerceAndCustomFormatsAndStripsUnsafeUrls() {
        val wooJson = """
            [
              {
                "id": 101,
                "name": "کیف دوشی زنانه چرم بزی",
                "price": "2450000",
                "stock_quantity": 7,
                "short_description": "<p>چرم طبیعی دست‌دوز با یراق برنجی</p>",
                "permalink": "https://shop.bazoyar.ir/product/101",
                "images": [{"src": "https://shop.bazoyar.ir/img/101.jpg"}]
              },
              {
                "id": 102,
                "name": "کفش مجلسی آکسفورد",
                "regular_price": "3800000",
                "stock_status": "outofstock",
                "permalink": "http://insecure.example.com/102",
                "images": [{"src": "javascript:alert(1)"}]
              }
            ]
        """.trimIndent()

        val products = WebsiteCatalogSyncService.parseProductsJson(wooJson)
        assertEquals(2, products.size)

        val first = products[0]
        assertEquals("web_101", first.id)
        assertEquals(2_450_000L, first.priceToman)
        assertEquals(7L, first.stockCount)
        assertEquals(ProductCategory.BAGS_WOMEN.name, first.category)
        assertEquals("چرم طبیعی دست‌دوز با یراق برنجی", first.description)
        assertEquals("https://shop.bazoyar.ir/img/101.jpg", first.imageUrl)
        assertEquals("https://shop.bazoyar.ir/product/101", first.paymentUrl)

        val second = products[1]
        assertEquals(0L, second.stockCount)
        assertEquals(ProductCategory.SHOES_FORMAL.name, second.category)
        assertNull(second.imageUrl)
        assertNull(second.paymentUrl)
    }
}
