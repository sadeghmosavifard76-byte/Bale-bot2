package com.example.security

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.SecretStore
import com.example.data.local.database.CharmYarDatabase
import com.example.util.BackupManager
import com.example.util.BackupPaymentUrlValidator
import com.example.util.BackupValidationException
import com.example.util.PaymentUrlValidationResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupRestoreSecurityTest {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private lateinit var secretStore: SecretStore
    private lateinit var prefsRepo: BotPreferencesRepository
    private lateinit var backupManager: BackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        secretStore = SecretStore(context)
        prefsRepo = BotPreferencesRepository(context, secretStore)
        backupManager = BackupManager(db, prefsRepo)
    }

    @After
    fun tearDown() {
        db.close()
        secretStore.clearAll()
    }

    @Test
    fun paymentUrlValidator_acceptsValidHttpsAndEmpty_rejectsHttpWhitespaceLongAndUnsafeHosts() {
        // Valid empty & HTTPS URLs
        assertEquals(
            PaymentUrlValidationResult.Valid(""),
            BackupPaymentUrlValidator.validateOptional("", "درگاه")
        )
        assertEquals(
            PaymentUrlValidationResult.Valid("https://zarinp.al/charmyar"),
            BackupPaymentUrlValidator.validateOptional("https://zarinp.al/charmyar", "درگاه")
        )
        assertEquals(
            PaymentUrlValidationResult.Valid("https://snapppay.ir/checkout?order=12&ref=ok"),
            BackupPaymentUrlValidator.validateOptional("HTTPS://snapppay.ir/checkout?order=12&ref=ok", "اسنپ‌پی")
        )

        // Rejected: non-HTTPS schemes & schemeless
        val nonHttpsCases = listOf(
            "http://zarinp.al/charmyar",
            "zarinp.al/charmyar",
            "javascript:alert(1)",
            "data:text/html,<h1>x</h1>",
            "file:///etc/passwd",
            "ftp://files.example.ir/pay"
        )
        nonHttpsCases.forEach { bad ->
            val res = BackupPaymentUrlValidator.validateOptional(bad, "اسنپ‌پی")
            assertTrue("Expected Invalid for $bad", res is PaymentUrlValidationResult.Invalid)
            val reason = (res as PaymentUrlValidationResult.Invalid).reasonFa
            assertTrue("Expected Persian https error for $bad, got: $reason", reason.contains("https://"))
        }

        // Rejected: whitespace / control characters (leading, trailing, internal, blank-only)
        val whitespaceCases = listOf(
            "   ",
            " https://zarinp.al/shop",
            "https://zarinp.al/shop ",
            "https://zarinp.al/my shop",
            "https://zarinp.al/shop\nnext",
            "https://zarinp.al/shop\t1"
        )
        whitespaceCases.forEach { bad ->
            val res = BackupPaymentUrlValidator.validateOptional(bad, "ترب‌پی")
            assertTrue("Expected Invalid for whitespace URL: '$bad'", res is PaymentUrlValidationResult.Invalid)
            val reason = (res as PaymentUrlValidationResult.Invalid).reasonFa
            assertTrue("Expected Persian whitespace error, got: $reason", reason.contains("فضای خالی"))
        }

        // Rejected: excessive length (> 512 chars)
        val tooLongUrl = "https://zarinp.al/" + "a".repeat(BackupPaymentUrlValidator.MAX_PAYMENT_URL_LENGTH)
        val longRes = BackupPaymentUrlValidator.validateOptional(tooLongUrl, "دیجی‌پی")
        assertTrue(longRes is PaymentUrlValidationResult.Invalid)
        assertTrue((longRes as PaymentUrlValidationResult.Invalid).reasonFa.contains("طول"))

        // Rejected: unsafe hosts, credentials, or bot token leakage
        val unsafeHostCases = listOf(
            "https://localhost/pay",
            "https://127.0.0.1/pay",
            "https://192.168.1.10/pay",
            "https://user:pass@zarinp.al/pay",
            "https://tapi.bale.ai/file/bot123456789:SECRET_TOKEN_XYZ/pay"
        )
        unsafeHostCases.forEach { bad ->
            val res = BackupPaymentUrlValidator.validateOptional(bad, "درگاه")
            assertTrue("Expected Invalid for unsafe URL: $bad", res is PaymentUrlValidationResult.Invalid)
        }
    }

    @Test
    fun restoreNonSensitiveSettings_rejectsInvalidPaymentLinksAndPreservesExistingSettings() = runBlocking {
        // Seed valid baseline settings
        prefsRepo.restoreNonSensitiveSettings(
            shopName = "چرم اصیل تبریز",
            welcomeMessage = "خوش آمدید",
            defaultGateway = "https://zarinp.al/asil",
            snappPayUrl = "https://snapppay.ir/asil",
            torobPayUrl = "https://torobpay.ir/asil",
            digiPayUrl = "https://mydigipay.com/asil",
            aiAutoAssist = true,
            autoVoiceReply = true
        )

        // 1. Reject http:// link without mutating existing settings
        try {
            prefsRepo.restoreNonSensitiveSettings(
                shopName = "فروشگاه جعلی",
                welcomeMessage = "تغییر",
                defaultGateway = "https://zarinp.al/asil",
                snappPayUrl = "http://snapppay.ir/insecure",
                torobPayUrl = "",
                digiPayUrl = "",
                aiAutoAssist = false,
                autoVoiceReply = false
            )
            fail("Expected BackupValidationException for http:// payment link")
        } catch (e: BackupValidationException) {
            assertTrue(e.message.orEmpty().contains("https://"))
        }

        // 2. Reject link with whitespace without mutating existing settings
        try {
            prefsRepo.restoreNonSensitiveSettings(
                shopName = "فروشگاه جعلی",
                welcomeMessage = "تغییر",
                defaultGateway = "https://zarinp.al/bad space",
                snappPayUrl = "",
                torobPayUrl = "",
                digiPayUrl = "",
                aiAutoAssist = false,
                autoVoiceReply = false
            )
            fail("Expected BackupValidationException for whitespace payment link")
        } catch (e: BackupValidationException) {
            assertTrue(e.message.orEmpty().contains("فضای خالی"))
        }

        // Verify original settings were completely preserved
        val stored = prefsRepo.settingsFlow.first()
        assertEquals("چرم اصیل تبریز", stored.shopName)
        assertEquals("https://zarinp.al/asil", stored.defaultCardOrGateway)
        assertEquals("https://snapppay.ir/asil", stored.snappPayUrl)
        assertEquals("https://torobpay.ir/asil", stored.torobPayUrl)
        assertEquals("https://mydigipay.com/asil", stored.digiPayUrl)
    }

    @Test
    fun backupManager_rejectsUnknownSchemaVersionAndCorruptJson_withPersianMessage() = runBlocking {
        // Unknown / unsupported / missing / non-integer schemaVersion cases
        val badSchemaPayloads = listOf(
            """{"app":"charmyar_bale","schemaVersion":99}""",
            """{"app":"charmyar_bale","schemaVersion":0}""",
            """{"app":"charmyar_bale","schemaVersion":-1}""",
            """{"app":"charmyar_bale","schemaVersion":"2"}""",
            """{"app":"charmyar_bale"}"""
        )
        badSchemaPayloads.forEach { json ->
            val previewResult = backupManager.previewFromJson(json)
            assertTrue("Expected failure for schema payload: $json", previewResult.isFailure)
            val msg = previewResult.exceptionOrNull()?.message.orEmpty()
            assertTrue("Expected Persian schemaVersion error, got: $msg", msg.contains("نسخه"))
        }

        // Corrupt / malformed JSON cases
        val corruptJsonPayloads = listOf(
            "",
            "   ",
            "{not valid json",
            """["array","instead","of","object"]""",
            """{"app":"charmyar_bale","schemaVersion":2} trailing_garbage""",
            """{"app":"other_app","schemaVersion":2}""",
            """{"app":"charmyar_bale","schemaVersion":2,"settings":"not_an_object"}""",
            """{"app":"charmyar_bale","schemaVersion":2,"leather_products":{"bad":true}}""",
            """{"app":"charmyar_bale","schemaVersion":2,"leather_products":["not_an_object"]}"""
        )
        corruptJsonPayloads.forEach { json ->
            val res = backupManager.restoreFromJson(json)
            assertTrue("Expected failure for corrupt payload: $json", res.isFailure)
            val msg = res.exceptionOrNull()?.message.orEmpty()
            assertTrue(
                "Expected non-blank Persian error for corrupt payload '$json', got: $msg",
                msg.any { it in '\u0600'..'\u06FF' }
            )
        }
    }

    @Test
    fun backupManager_rejectsInvalidPaymentLinksAtomically_beforeMutatingDatabaseOrSettings() = runBlocking {
        prefsRepo.restoreNonSensitiveSettings(
            shopName = "فروشگاه امن",
            welcomeMessage = "سلام",
            defaultGateway = "https://zarinp.al/safe",
            snappPayUrl = "https://snapppay.ir/safe",
            torobPayUrl = "",
            digiPayUrl = "",
            aiAutoAssist = true,
            autoVoiceReply = true
        )

        // Valid settings, but invalid http:// URL inside payment_links table -> MUST abort everything
        val poisonedTableJson = """
            {
              "app": "charmyar_bale",
              "schemaVersion": 2,
              "settings": {
                "shopName": "فروشگاه جدید",
                "welcomeMessage": "خوش آمدید",
                "defaultCardOrGateway": "https://zarinp.al/new",
                "snappPayUrl": "https://snapppay.ir/new",
                "torobPayUrl": "",
                "digiPayUrl": "",
                "aiAutoAssistEnabled": true,
                "autoVoiceReplyEnabled": true
              },
              "leather_products": [
                {
                  "id": "prod_atomic_1",
                  "title": "کیف چرم طبیعی"
                }
              ],
              "payment_links": [
                {
                  "id": "pay_bad_1",
                  "title": "فاکتور تست",
                  "url": "http://insecure.example.ir/pay"
                }
              ]
            }
        """.trimIndent()

        val result = backupManager.restoreFromJson(poisonedTableJson)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("https://"))

        // Verify ZERO partial writes happened to settings OR Room tables
        val settingsAfter = prefsRepo.settingsFlow.first()
        assertEquals("فروشگاه امن", settingsAfter.shopName)
        assertEquals("https://zarinp.al/safe", settingsAfter.defaultCardOrGateway)
        assertEquals(0, db.leatherProductDao().getAllOnce().size)
        assertEquals(0, db.paymentLinkDao().getAllOnce().size)
    }

    @Test
    fun backupManager_previewShowsShopNameAndPaymentLinks_withoutMutatingUntilConfirmed() = runBlocking {
        // Seed initial state
        prefsRepo.restoreNonSensitiveSettings(
            shopName = "چرم قدیمی",
            welcomeMessage = "پیام قبلی",
            defaultGateway = "https://zarinp.al/old",
            snappPayUrl = "https://snapppay.ir/old",
            torobPayUrl = "",
            digiPayUrl = "",
            aiAutoAssist = true,
            autoVoiceReply = true
        )

        val validBackupJson = """
            {
              "app": "charmyar_bale",
              "schemaVersion": 2,
              "exportedAtEpochMs": 1750000999000,
              "settings": {
                "shopName": "چرم دست‌دوز پارس",
                "welcomeMessage": "به فروشگاه چرم دست‌دوز پارس خوش آمدید",
                "defaultCardOrGateway": "https://zarinp.al/pars",
                "snappPayUrl": "https://snapppay.ir/pars",
                "torobPayUrl": "https://torobpay.ir/pars",
                "digiPayUrl": "https://mydigipay.com/pars",
                "aiAutoAssistEnabled": true,
                "autoVoiceReplyEnabled": false
              },
              "payment_links": [
                {
                  "id": "pl_1",
                  "title": "فاکتور کیف اداری",
                  "customerName": "رضا",
                  "url": "https://zarinp.al/inv-101"
                }
              ],
              "leather_products": [
                {
                  "id": "p_1",
                  "title": "کیف اداری چرم گاوی",
                  "paymentUrl": "https://idpay.ir/pars/bag-1"
                }
              ]
            }
        """.trimIndent()

        // Step 1: Preview ONLY — must expose shop name & payment links, and must NOT mutate anything yet
        val previewRes = backupManager.previewFromJson(validBackupJson)
        assertTrue("Expected preview success, got: ${previewRes.exceptionOrNull()}", previewRes.isSuccess)
        val preview = previewRes.getOrThrow()

        assertEquals(2, preview.schemaVersion)
        assertEquals("چرم قدیمی", preview.currentShopName)
        assertEquals("چرم دست‌دوز پارس", preview.incomingShopName)
        assertTrue(preview.shopNameWillChange)
        assertEquals(2, preview.totalRecords)

        val snappPreview = preview.settingsPaymentLinks.firstOrNull { it.labelFa == "اسنپ‌پی" }
        assertNotNull(snappPreview)
        assertEquals("https://snapppay.ir/old", snappPreview!!.currentUrl)
        assertEquals("https://snapppay.ir/pars", snappPreview.incomingUrl)
        assertTrue(snappPreview.hasChange)

        assertTrue(preview.tablePaymentLinks.any { it.incomingUrl == "https://zarinp.al/inv-101" })
        assertTrue(preview.tablePaymentLinks.any { it.incomingUrl == "https://idpay.ir/pars/bag-1" })

        // Confirm NOTHING changed in DataStore or Room before manager confirmation
        val settingsBeforeConfirm = prefsRepo.settingsFlow.first()
        assertEquals("چرم قدیمی", settingsBeforeConfirm.shopName)
        assertEquals("https://snapppay.ir/old", settingsBeforeConfirm.snappPayUrl)
        assertEquals(0, db.paymentLinkDao().getAllOnce().size)
        assertEquals(0, db.leatherProductDao().getAllOnce().size)

        // Step 2: Manager confirms -> applyPreview writes the validated data
        val applyRes = backupManager.applyPreview(preview)
        assertTrue(applyRes.isSuccess)
        assertEquals(2, applyRes.getOrThrow().restoredRecords)

        val settingsAfterConfirm = prefsRepo.settingsFlow.first()
        assertEquals("چرم دست‌دوز پارس", settingsAfterConfirm.shopName)
        assertEquals("https://zarinp.al/pars", settingsAfterConfirm.defaultCardOrGateway)
        assertEquals("https://snapppay.ir/pars", settingsAfterConfirm.snappPayUrl)
        assertEquals("https://torobpay.ir/pars", settingsAfterConfirm.torobPayUrl)
        assertEquals("https://mydigipay.com/pars", settingsAfterConfirm.digiPayUrl)
        assertFalse(settingsAfterConfirm.autoVoiceReplyEnabled)

        assertEquals("https://zarinp.al/inv-101", db.paymentLinkDao().getAllOnce().single().url)
        assertEquals("https://idpay.ir/pars/bag-1", db.leatherProductDao().findById("p_1")?.paymentUrl)
    }
}
