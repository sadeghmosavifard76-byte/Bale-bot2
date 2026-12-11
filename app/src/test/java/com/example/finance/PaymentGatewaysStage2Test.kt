package com.example.finance

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.LeatherAiRepository
import com.example.crm.CrmIntelligence
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.CrmStore
import com.example.data.local.SecretStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.repository.OfflineFirstShopRepository
import com.example.service.BaleAutoResponderEngine
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PaymentGatewaysStage2Test {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private lateinit var server: MockWebServer
    private lateinit var baleService: BaleBotService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
        baleService = BaleBotService(
            baseUrl = server.url("/").toString().trimEnd('/'),
            retryBackoffBaseMs = 1L
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun paymentUrlNormalizer_trimsPrependsHttpsAndRejectsInvalidUrls() {
        assertEquals("https://zarinp.al/charmyar", PaymentUrlNormalizer.normalize("  zarinp.al/charmyar  "))
        assertEquals("https://snapppay.ir/pay/123", PaymentUrlNormalizer.normalize("snapppay.ir/pay/123"))
        assertEquals("http://shop.example.ir/pay", PaymentUrlNormalizer.normalize("http://shop.example.ir/pay"))
        assertEquals("https://idpay.ir/shop", PaymentUrlNormalizer.normalize("HTTPS://idpay.ir/shop"))
        assertEquals("https://digipay.ir/checkout", PaymentUrlNormalizer.normalize("//digipay.ir/checkout"))
        assertNull(PaymentUrlNormalizer.normalize("   "))
        assertNull(PaymentUrlNormalizer.normalize("not a valid link"))
        assertNull(PaymentUrlNormalizer.normalize("javascript:alert(1)"))
        assertNull(PaymentUrlNormalizer.normalize("localhost"))
    }

    @Test
    fun bankCardValidator_handlesPersianDigits16DigitsAndLuhnNonBlocking() {
        val validCard = buildValidLuhnCard("603799184512889")
        val persianCard = SecretMasker.toPersianDigits(
            "${validCard.substring(0, 4)} ${validCard.substring(4, 8)} ${validCard.substring(8, 12)} ${validCard.substring(12, 16)}"
        )

        val validResult = BankCardValidator.validate(validCard)
        assertTrue("Valid ASCII card should pass Luhn", validResult.isValid)
        assertNull(validResult.warningFa)
        assertEquals(validCard, validResult.normalizedDigits)

        val persianResult = BankCardValidator.validate(persianCard)
        assertTrue("Valid Persian-digit card should pass Luhn", persianResult.isValid)
        assertNull(persianResult.warningFa)
        assertEquals(validCard, persianResult.normalizedDigits)

        val badLast = ((validCard.last() - '0' + 1) % 10)
        val badLuhnCard = validCard.dropLast(1) + badLast
        val badLuhnResult = BankCardValidator.validate(badLuhnCard)
        assertFalse("Invalid Luhn card must be flagged", badLuhnResult.isValid)
        assertNotNull(badLuhnResult.warningFa)
        assertTrue(badLuhnResult.warningFa!!.contains("Luhn"))

        val shortResult = BankCardValidator.validate("۶۰۳۷۹۹۱۸")
        assertFalse(shortResult.isValid)
        assertNotNull(shortResult.warningFa)
        assertTrue(shortResult.warningFa!!.contains("۱۶ رقم"))
    }

    @Test
    fun secretMasker_maskCardDisplayFa_formatsWithAndWithoutOwnerCleanly() {
        val withOwner = SecretMasker.maskCardDisplayFa("6037991845121234", "موسوی")
        assertEquals("۶۰۳۷ •••• •••• ۱۲۳۴ – موسوی", withOwner)

        val withoutOwner = SecretMasker.maskCardDisplayFa("۶۰۳۷-۹۹۱۸-۴۵۱۲-۱۲۳۴", "   ")
        assertEquals("۶۰۳۷ •••• •••• ۱۲۳۴", withoutOwner)
        assertFalse("Must never contain empty parentheses", withoutOwner.contains("()"))
        assertFalse("Must never end with dangling dash", withoutOwner.contains("–"))
    }

    @Test
    fun multiGatewayPaymentKeyboard_normalizesLinksAndMergesBotSettingsAndPaymentLinksTable() {
        val validCard = buildValidLuhnCard("603799184512123")
        val settings = BotSettings(
            paymentProviderToken = "bale_provider_tok_999",
            snappPayUrl = "snapppay.ir/charmyar", // No https://
            torobPayUrl = "", // Will come from PaymentLink table!
            digiPayUrl = "  mydigipay.com/charmyar  ",
            zarinpalManualUrl = "zarinp.al/charmyar",
            idpayManualUrl = "", // Will come from PaymentLink table!
            defaultCardOrGateway = "pay.charmyar.ir/vip",
            cardNumber = validCard,
            cardOwnerName = ""
        )
        val tableLinks = listOf(
            PaymentLink(
                id = "pl_torob",
                title = "ترب‌پی فروشگاه",
                gatewayType = GatewayType.TOROB_PAY.name,
                url = "torobpay.ir/shop/charm",
                status = PaymentStatus.PENDING.name
            ),
            PaymentLink(
                id = "pl_idpay",
                title = "آیدی‌پی فروشگاه",
                gatewayType = GatewayType.IDPAY.name,
                url = "idpay.ir/charmyar",
                status = PaymentStatus.PENDING.name
            )
        )

        val statuses = PaymentGatewayCatalog.resolveAll(settings, tableLinks)
        assertEquals(8, statuses.size)
        assertTrue("All 8 configured & enabled gateways must be shown", statuses.all { it.shownInBot })
        assertEquals(
            "https://torobpay.ir/shop/charm",
            statuses.first { it.gateway == GatewayType.TOROB_PAY }.effectiveUrl
        )
        assertEquals(
            GatewayLinkSource.PAYMENT_LINKS_TABLE,
            statuses.first { it.gateway == GatewayType.TOROB_PAY }.source
        )

        val keyboardObj = BaleInlineKeyboards.multiGatewayPaymentKeyboard(
            settings = settings,
            trackingCode = "ORD77",
            paymentLinks = tableLinks
        )
        val rows = keyboardObj.getJSONArray("inline_keyboard")
        val keyboardStr = keyboardObj.toString().replace("\\/", "/")
        // All 8 configured & enabled gateways, one per clean row
        assertEquals(8, rows.length())
        assertTrue(keyboardStr.contains("https://snapppay.ir/charmyar"))
        assertTrue(keyboardStr.contains("https://torobpay.ir/shop/charm"))
        assertTrue(keyboardStr.contains("https://mydigipay.com/charmyar"))
        assertTrue(keyboardStr.contains("https://zarinp.al/charmyar"))
        assertTrue(keyboardStr.contains("https://idpay.ir/charmyar"))
        assertTrue(keyboardStr.contains("https://pay.charmyar.ir/vip"))
        assertTrue(keyboardStr.contains("pay:bale:ord77"))
        assertTrue(keyboardStr.contains("pay:card:ord77"))

        // Disabling SnappPay removes it from keyboard and reports Persian reason
        val disabledSnapp = settings.copy(snappPayEnabled = false)
        val snappStatus = PaymentGatewayCatalog.resolveSingle(GatewayType.SNAPP_PAY, disabledSnapp, tableLinks)
        assertFalse(snappStatus.shownInBot)
        assertEquals("در ربات نمایش داده نمی‌شود", snappStatus.statusLabelFa)
        assertTrue(snappStatus.reasonFa.contains("غیرفعال"))
        val kbWithoutSnapp = BaleInlineKeyboards.multiGatewayPaymentKeyboard(
            settings = disabledSnapp,
            trackingCode = "ORD77",
            paymentLinks = tableLinks
        ).toString()
        assertFalse(kbWithoutSnapp.contains("snapppay.ir"))
    }

    @Test
    fun crmIntelligence_detectRequestedGateway_matchesAllIranianGateways() {
        assertEquals(GatewayType.SNAPP_PAY, CrmIntelligence.detectRequestedGateway("میشه با اسنپ پرداخت کنم؟"))
        assertEquals(GatewayType.TOROB_PAY, CrmIntelligence.detectRequestedGateway("پرداخت اقساطی با ترب‌پی دارید؟"))
        assertEquals(GatewayType.DIGIPAY, CrmIntelligence.detectRequestedGateway("لینک دیجی پی رو بفرستید"))
        assertEquals(GatewayType.ZARINPAL, CrmIntelligence.detectRequestedGateway("می‌خوام با زرین‌پال تسویه کنم"))
        assertEquals(GatewayType.IDPAY, CrmIntelligence.detectRequestedGateway("لینک آیدی پی بدید لطفاً"))
        assertEquals(GatewayType.BALE_WALLET, CrmIntelligence.detectRequestedGateway("با کیف پول بله می‌زنم"))
        assertEquals(GatewayType.CARD_TO_CARD, CrmIntelligence.detectRequestedGateway("شماره کارت بفرستید واریز کنم"))
        assertEquals(GatewayType.CUSTOM_LINK, CrmIntelligence.detectRequestedGateway("لینک اختصاصی پرداخت رو می‌خوام"))
        assertNull(CrmIntelligence.detectRequestedGateway("سلام قیمت کیف چرم چنده؟"))
    }

    @Test
    fun autoResponder_routesDirectGatewayIntentAndCardToCardWithoutEmptyParens() = runBlocking {
        val crmStore = CrmStore(context, db.botMessageDao())
        val localRepo = OfflineFirstShopRepository(context, db)
        val engine = BaleAutoResponderEngine(
            baleService = baleService,
            aiRepository = LeatherAiRepository(),
            shopRepositoryProvider = { localRepo },
            crmStore = crmStore,
            voiceAudioHelper = VoiceAudioHelper(context),
            appContext = context
        )

        val validCard = buildValidLuhnCard("603799184512123")
        val settings = BotSettings(
            botToken = "123456:TestBotTokenForStage2",
            shopName = "امپراطور چرم",
            cardNumber = validCard,
            cardOwnerName = "", // Intentionally blank to verify no empty ()
            aiAutoAssistEnabled = false
        )
        val tableLinks = listOf(
            PaymentLink(
                id = "pl_snapp_1",
                title = "اسنپ‌پی فروشگاه",
                gatewayType = GatewayType.SNAPP_PAY.name,
                url = "snapppay.ir/emperor-leather", // Missing https:// on purpose
                status = PaymentStatus.PENDING.name
            )
        )

        // 1) Customer asks to pay with SnappPay -> direct link from PaymentLink table with https://
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":701}}"""))
        val snappOutcome = engine.handleIncomingMessage(
            incoming = IncomingBaleMessage(
                updateId = 1001L,
                messageId = 2001L,
                chatId = "555001",
                senderName = "مشتری اول",
                senderUsername = "cust1",
                text = "با اسنپ پرداخت کنم"
            ),
            settings = settings,
            rules = emptyList(),
            products = emptyList(),
            trainingItems = emptyList(),
            autoRespondEnabled = true,
            paymentLinks = tableLinks
        )
        assertTrue("Bot must directly reply to SnappPay request", snappOutcome.repliedByRule)
        assertTrue(snappOutcome.textSent)
        val snappReqJson = JSONObject(server.takeRequest().body.readUtf8())
        val snappSentText = snappReqJson.getString("text")
        val snappMarkupStr = snappReqJson.optJSONObject("reply_markup")?.toString().orEmpty().replace("\\/", "/")
        assertTrue("Reply text must include normalized https:// SnappPay link", snappSentText.contains("https://snapppay.ir/emperor-leather"))
        assertTrue("Inline button must include normalized https:// SnappPay link", snappMarkupStr.contains("https://snapppay.ir/emperor-leather"))

        // 2) Customer asks for card number with blank owner -> sends card + receipt request and NO empty ()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"result":{"message_id":702}}"""))
        val cardOutcome = engine.handleIncomingMessage(
            incoming = IncomingBaleMessage(
                updateId = 1002L,
                messageId = 2002L,
                chatId = "555002",
                senderName = "مشتری دوم",
                senderUsername = "cust2",
                text = "شماره کارت بفرستید لطفاً"
            ),
            settings = settings,
            rules = emptyList(),
            products = emptyList(),
            trainingItems = emptyList(),
            autoRespondEnabled = true,
            paymentLinks = tableLinks
        )
        assertTrue("Bot must directly reply to Card-to-Card request", cardOutcome.repliedByRule)
        val cardReqJson = JSONObject(server.takeRequest().body.readUtf8())
        val sentText = cardReqJson.getString("text")
        assertTrue("Sent card reply must include the card number", sentText.contains(validCard))
        assertTrue("Sent card reply must ask for receipt photo", sentText.contains("رسید"))
        assertFalse("Must never contain empty parentheses when owner name is blank", sentText.contains("()"))

        // CRM stored outgoing message must NOT store raw 16-digit card number
        val storedMessages = db.botMessageDao().observeAllMessages().first()
        val outgoingCardMsg = storedMessages.lastOrNull { it.chatId == "555002" && it.fromSeller }
        assertNotNull("Outgoing card message should be logged in CRM", outgoingCardMsg)
        assertFalse(
            "Stored CRM reply must mask raw card number",
            outgoingCardMsg!!.text.contains(validCard)
        )
    }

    @Test
    fun botPreferencesRepository_preservesSecretsWhenBlankAndDeletesOnlyExplicitlyCleared() = runBlocking {
        val secretStore = SecretStore(context)
        secretStore.clearAll()
        val repo = BotPreferencesRepository(context, secretStore)
        val validCard = buildValidLuhnCard("603799184512123")

        // 1) Save initial secrets + gateway switches
        repo.saveSettings(
            BotSettings(
                botToken = "112233:SecretTokenAlpha_9999",
                paymentProviderToken = "prov_secret_888",
                cardNumber = validCard,
                cardOwnerName = "موسوی",
                snappPayUrl = "snapppay.ir/shop",
                snappPayEnabled = false
            )
        )
        val afterFirstSave = repo.settingsFlow.first()
        assertEquals("112233:SecretTokenAlpha_9999", afterFirstSave.botToken)
        assertEquals("prov_secret_888", afterFirstSave.paymentProviderToken)
        assertEquals(validCard, afterFirstSave.cardNumber)
        assertEquals("موسوی", afterFirstSave.cardOwnerName)
        assertFalse(afterFirstSave.snappPayEnabled)

        // 2) Save again with blank secret fields -> MUST preserve all previous values
        repo.saveSettings(
            afterFirstSave.copy(
                botToken = "",
                paymentProviderToken = "",
                cardNumber = "",
                cardOwnerName = "",
                zarinpalManualUrl = "zarinp.al/emperor"
            )
        )
        val afterBlankSave = repo.settingsFlow.first()
        assertEquals("112233:SecretTokenAlpha_9999", afterBlankSave.botToken)
        assertEquals("prov_secret_888", afterBlankSave.paymentProviderToken)
        assertEquals(validCard, afterBlankSave.cardNumber)
        assertEquals("موسوی", afterBlankSave.cardOwnerName)
        assertEquals("zarinp.al/emperor", afterBlankSave.zarinpalManualUrl)

        // 3) Explicitly delete ONLY card number & card owner -> only those two are cleared
        repo.saveSettings(
            settings = afterBlankSave.copy(cardNumber = "", cardOwnerName = "", botToken = ""),
            explicitlyClearedSecrets = setOf(SecretStore.KEY_CARD_NUMBER, SecretStore.KEY_CARD_OWNER)
        )
        val afterExplicitDelete = repo.settingsFlow.first()
        assertEquals("", afterExplicitDelete.cardNumber)
        assertEquals("", afterExplicitDelete.cardOwnerName)
        assertEquals("112233:SecretTokenAlpha_9999", afterExplicitDelete.botToken)
        assertEquals("prov_secret_888", afterExplicitDelete.paymentProviderToken)
    }

    private fun buildValidLuhnCard(first15Digits: String): String {
        require(first15Digits.length == 15)
        for (check in 0..9) {
            val candidate = "$first15Digits$check"
            if (BankCardValidator.passesLuhn(candidate)) return candidate
        }
        error("Could not generate Luhn check digit")
    }
}
