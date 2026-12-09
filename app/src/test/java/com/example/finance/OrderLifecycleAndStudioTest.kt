package com.example.finance

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SecretCredentials
import com.example.data.local.SecretStore
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.studio.CanvasPosterGenerator
import com.example.studio.ContentPolicyGuard
import com.example.studio.PostTemplate
import com.example.studio.PostTone
import com.example.studio.PosterSize
import com.example.studio.PosterSpec
import com.example.studio.PosterTheme
import com.example.util.SecretMasker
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
class OrderLifecycleAndStudioTest {

    // ------------------------------------------------------------------------
    // 1. Order Lifecycle Tests (PENDING -> PAID -> CONFIRMED -> SHIPPED)
    // ------------------------------------------------------------------------

    @Test
    fun orderLifecycle_allowsCanonicalFourStageProgression() {
        assertEquals(
            listOf(PaymentStatus.PENDING, PaymentStatus.PAID, PaymentStatus.CONFIRMED, PaymentStatus.SHIPPED),
            OrderLifecycleManager.lifecycleStages
        )

        val step1 = OrderLifecycleManager.validateTransition(PaymentStatus.PENDING, PaymentStatus.PAID)
        assertTrue(step1 is OrderTransitionResult.Allowed)
        assertFalse((step1 as OrderTransitionResult.Allowed).shouldAutoNotifyCustomer)

        val step2 = OrderLifecycleManager.validateTransition(PaymentStatus.PAID, PaymentStatus.CONFIRMED)
        assertTrue(step2 is OrderTransitionResult.Allowed)
        assertTrue((step2 as OrderTransitionResult.Allowed).shouldAutoNotifyCustomer)

        val step3 = OrderLifecycleManager.validateTransition(PaymentStatus.CONFIRMED, PaymentStatus.SHIPPED)
        assertTrue(step3 is OrderTransitionResult.Allowed)
        assertTrue((step3 as OrderTransitionResult.Allowed).shouldAutoNotifyCustomer)

        assertNull(OrderLifecycleManager.nextStage(PaymentStatus.SHIPPED))
    }

    @Test
    fun orderLifecycle_rejectsSkippingOrBackwardTransitions() {
        // Cannot skip PAID or CONFIRMED
        assertTrue(
            OrderLifecycleManager.validateTransition(PaymentStatus.PENDING, PaymentStatus.CONFIRMED) is OrderTransitionResult.Rejected
        )
        assertTrue(
            OrderLifecycleManager.validateTransition(PaymentStatus.PENDING, PaymentStatus.SHIPPED) is OrderTransitionResult.Rejected
        )
        assertTrue(
            OrderLifecycleManager.validateTransition(PaymentStatus.PAID, PaymentStatus.SHIPPED) is OrderTransitionResult.Rejected
        )
        // Cannot go backward or cancel once shipped
        assertTrue(
            OrderLifecycleManager.validateTransition(PaymentStatus.SHIPPED, PaymentStatus.CONFIRMED) is OrderTransitionResult.Rejected
        )
        assertTrue(
            OrderLifecycleManager.validateTransition(PaymentStatus.SHIPPED, PaymentStatus.EXPIRED) is OrderTransitionResult.Rejected
        )
        // Same state transition rejected
        assertTrue(
            OrderLifecycleManager.validateTransition(PaymentStatus.PAID, PaymentStatus.PAID) is OrderTransitionResult.Rejected
        )
    }

    @Test
    fun orderLifecycle_customerTrackingNoticeContainsTrackingAndPostalCodes() {
        val order = PaymentLink(
            id = "ord-1",
            title = "کیف اداری چرم گاوی",
            productName = "کیف اداری کلاسیک",
            amountToman = 6_850_000L,
            trackingCode = "CHM-261208-AB34CD"
        )
        val confirmedNotice = OrderLifecycleManager.buildCustomerTrackingNotice(
            order = order,
            newStatus = PaymentStatus.CONFIRMED,
            shopName = "آتلیه چرم اصیل"
        )
        assertTrue(confirmedNotice.contains("CHM-261208-AB34CD"))
        assertTrue(confirmedNotice.contains("تأیید شد"))

        val shippedNotice = OrderLifecycleManager.buildCustomerTrackingNotice(
            order = order,
            newStatus = PaymentStatus.SHIPPED,
            shopName = "آتلیه چرم اصیل",
            postalTrackingCode = "12345678901234567890"
        )
        assertTrue(shippedNotice.contains("CHM-261208-AB34CD"))
        assertTrue(shippedNotice.contains("12345678901234567890"))
        assertTrue(shippedNotice.contains("ارسال شد"))
    }

    // ------------------------------------------------------------------------
    // 2. Unique Tracking Code Generator Tests
    // ------------------------------------------------------------------------

    @Test
    fun trackingCodeGenerator_generates1000UniqueValidCodes() {
        val generated = mutableSetOf<String>()
        val fixedTimestamp = 1796736000000L
        repeat(1_000) {
            val code = TrackingCodeGenerator.generateUnique(
                existingCodes = generated,
                nowMillis = fixedTimestamp
            )
            assertTrue("Code should match CHM-YYMMDD-XXXXXX format: $code", TrackingCodeGenerator.isValidFormat(code))
            assertTrue("Duplicate tracking code generated: $code", generated.add(code))
        }
        assertEquals(1_000, generated.size)
    }

    @Test
    fun trackingCodeGenerator_avoidsExistingCollisions() {
        val existing = setOf("CHM-261208-ABCDEF", "CHM-261208-234567")
        val next = TrackingCodeGenerator.generateUnique(existingCodes = existing)
        assertFalse(next in existing)
        assertTrue(TrackingCodeGenerator.isValidFormat(next))
    }

    // ------------------------------------------------------------------------
    // 3. All 8 Payment Gateway Strategies + Manual Link Transparency
    // ------------------------------------------------------------------------

    @Test
    fun paymentStrategies_coverAllEightMethodsAndNeverSimulateFakeApiUrls() {
        assertEquals(8, GatewayType.PRIMARY_EIGHT.size)
        assertEquals(8, PaymentStrategyRegistry.allEightStrategies().size)

        val emptySettings = BotSettings(shopName = "چرم‌یار")
        val sampleLink = PaymentLink(
            title = "سفارش کفش آکسفورد",
            amountToman = 5_400_000L,
            trackingCode = "CHM-261208-XYZ789"
        )

        // Gateways requiring official credentials must transparently fall back to MANUAL_LINK when keys are absent
        val apiBackedGateways = listOf(
            GatewayType.BALE_WALLET,
            GatewayType.SNAPP_PAY,
            GatewayType.TOROB_PAY,
            GatewayType.DIGIPAY,
            GatewayType.ZARINPAL,
            GatewayType.IDPAY
        )
        apiBackedGateways.forEach { gw ->
            val res = PaymentStrategyRegistry.resolve(sampleLink.copy(gatewayType = gw.name), emptySettings)
            assertEquals("Expected MANUAL_LINK without keys for $gw", PaymentExecutionMode.MANUAL_LINK, res.mode)
            assertNull("Must not fabricate a fake payment URL for $gw", res.targetUrl)
            assertNotNull("Should explain Manual Link setup hint for $gw", res.missingSetupHintFa)
        }

        // Bale switches to native invoice mode ONLY when provider token is configured
        val baleWithToken = PaymentStrategyRegistry.resolve(
            sampleLink.copy(gatewayType = GatewayType.BALE_WALLET.name),
            emptySettings.copy(paymentProviderToken = "bale_provider_token_123456")
        )
        assertEquals(PaymentExecutionMode.NATIVE_BALE_INVOICE, baleWithToken.mode)

        // Card-to-card masks card number in UI display while never exposing full 16 digits
        val cardRes = PaymentStrategyRegistry.resolve(
            sampleLink.copy(gatewayType = GatewayType.CARD_TO_CARD.name),
            emptySettings.copy(cardNumber = "6037-9971-1234-5678", cardOwnerName = "سارا رضایی")
        )
        assertEquals(PaymentExecutionMode.CARD_TRANSFER, cardRes.mode)
        assertFalse("UI display must mask 16-digit card number", cardRes.uiSafeDisplay.contains("9971"))
        assertTrue(cardRes.uiSafeDisplay.contains("6037"))
        assertTrue(cardRes.uiSafeDisplay.contains("5678"))
    }

    // ------------------------------------------------------------------------
    // 4. Financial Secret Encryption & Card Masking
    // ------------------------------------------------------------------------

    @Test
    fun secretMasker_masksBankCardsInTextAndDirectHelper() {
        val rawCard = "6037-9918-4512-8899"
        val masked = SecretMasker.maskCardNumber(rawCard)
        assertEquals("6037-••••-••••-8899", masked)

        val logLine = "Card transfer to 6037 9918 4512 8899 completed"
        val sanitized = SecretMasker.sanitizeText(logLine)
        assertFalse(sanitized.contains("9918"))
        assertFalse(sanitized.contains("4512"))
        assertTrue(sanitized.contains("6037-••••-••••-8899"))
    }

    @Test
    fun secretStore_encryptsFinancialCredentialsAtRest() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SecretStore(context)
        store.save(
            SecretCredentials(
                cardNumber = "6037991845128899",
                cardOwnerName = "رضا محمدی",
                zarinpalMerchantId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                idpayApiKey = "idpay-secret-key-987654"
            )
        )
        val creds = store.readNow()
        assertEquals("6037991845128899", creds.cardNumber)
        assertEquals("رضا محمدی", creds.cardOwnerName)
        assertEquals("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", creds.zarinpalMerchantId)
        assertEquals("idpay-secret-key-987654", creds.idpayApiKey)
        assertTrue(store.isRawStoredValueEncrypted(SecretStore.KEY_CARD_NUMBER))
        assertTrue(store.isRawStoredValueEncrypted(SecretStore.KEY_ZARINPAL_MERCHANT))
        assertTrue(store.isRawStoredValueEncrypted(SecretStore.KEY_IDPAY_KEY))
    }

    // ------------------------------------------------------------------------
    // 5. Content Studio: 7 Templates x 4 Tones, Policy Guard, & Canvas Posters
    // ------------------------------------------------------------------------

    @Test
    fun contentStudio_hasExactTemplateToneSizeAndThemeCounts() {
        assertEquals(7, PostTemplate.entries.size)
        assertEquals(4, PostTone.entries.size)
        assertEquals(2, PosterSize.entries.size)
        assertEquals(4, PosterTheme.entries.size)
    }

    @Test
    fun contentPolicyGuard_blocksFlaggedProhibitedAndSecretLeakingContent() {
        val clean = ContentPolicyGuard.evaluateForPublish(
            title = "کیف اداری چرم گاوی دست‌دوز",
            body = "ساخته‌شده از چرم طبیعی تبریز با دوخت موم‌زده و گارانتی ۲۴ ماهه.",
            isFlaggedOrReported = false
        )
        assertTrue(clean.allowed)

        val flagged = ContentPolicyGuard.evaluateForPublish(
            title = "پست تبلیغاتی",
            body = "متن آزمایشی",
            isFlaggedOrReported = true
        )
        assertFalse(flagged.allowed)

        val prohibited = ContentPolicyGuard.evaluateForPublish(
            title = "پیشنهاد ویژه",
            body = "تضمین سود صددرصد و شرط‌بندی آنلاین",
            isFlaggedOrReported = false
        )
        assertFalse(prohibited.allowed)

        val leakedCard = ContentPolicyGuard.evaluateForPublish(
            title = "شماره حساب فروشگاه",
            body = "واریز به 6037-9918-4512-8899",
            isFlaggedOrReported = false
        )
        assertFalse(leakedCard.allowed)
    }

    @Test
    fun canvasPosterGenerator_rendersExact1080SquareAnd1080x1350PortraitInAllFourThemes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (size in PosterSize.entries) {
            for (theme in PosterTheme.entries) {
                val bmp = CanvasPosterGenerator.generatePosterBitmap(
                    context = context,
                    spec = PosterSpec(
                        brandName = "آتلیه چرم‌یار",
                        title = "کیف اداری چرم گاوی طبیعی",
                        subtitle = "دوخت دست‌دوز اصیل با یراق برنجی و ضمانت ۲۴ ماهه اصالت چرم",
                        priceBadge = "6,850,000 تومان",
                        footerCta = "سفارش در بله",
                        size = size,
                        theme = theme,
                        isAiGeneratedVisualOrCopy = true
                    )
                )
                assertEquals(size.widthPx, bmp.width)
                assertEquals(size.heightPx, bmp.height)
                bmp.recycle()
            }
        }
    }
}
