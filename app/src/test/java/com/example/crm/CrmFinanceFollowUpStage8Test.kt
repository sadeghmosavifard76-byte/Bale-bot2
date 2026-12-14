package com.example.crm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.LeatherAiRepository
import com.example.data.local.CustomerOrderStore
import com.example.data.local.CustomerRecord
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.data.remote.OutboundGuard
import com.example.util.PiiEncryptor
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrmFinanceFollowUpStage8Test {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private lateinit var store: FinanceCrmFollowUpStore
    private lateinit var customerOrderStore: CustomerOrderStore

    private val sampleProduct = LeatherProduct(
        id = "prod_ox_1",
        title = "کیف اداری چرم گاوی امپراطور",
        category = "BAGS_MEN",
        leatherType = "COWHIDE",
        priceToman = 6_450_000L,
        stockCount = 4L,
        sizes = "40x30",
        colors = "عسلی، مشکی",
        description = "چرم گاوی تمام‌رخ دست‌دوز تبریز"
    )

    private val validBotToken = "123456789:AABBCCDDEEFFGGHHIIJJKKLLMMNNOOPPQQR"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = FinanceCrmFollowUpStore(
            financialEventDao = db.financialEventDao(),
            crmMetaDao = db.crmCustomerMetaDao(),
            followUpDao = db.followUpScheduleDao()
        )
        customerOrderStore = CustomerOrderStore(
            customerDao = db.customerDao(),
            orderDao = db.orderDao(),
            encryptor = PiiEncryptor.forJvmTest()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun createMockBaleService(
        sentCounter: AtomicInteger,
        capturedBodies: MutableList<String> = mutableListOf(),
        outboundGuard: OutboundGuard = OutboundGuard()
    ): BaleBotService {
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val buffer = okio.Buffer()
                req.body?.writeTo(buffer)
                capturedBodies.add(buffer.readUtf8())
                val count = sentCounter.incrementAndGet()
                val body = """{"ok":true,"result":{"message_id":${1000 + count}}}"""
                    .toResponseBody("application/json; charset=utf-8".toMediaType())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            }
            .build()
        return BaleBotService(
            baseUrl = "https://tapi.bale.ai",
            retryBackoffBaseMs = 1L,
            client = fakeClient,
            outboundGuard = outboundGuard
        )
    }

    @Test
    fun financialLedger_recordsAll4EventTypes_switchesStatus_andApprovesReceipt() = runBlocking {
        val chatId = "chat_fin_1"
        val customerCode = "EC-1042"

        val reqEv = store.recordFinancialEvent(
            chatId = chatId,
            customerCode = customerCode,
            customerName = "مهدی کریمی",
            orderCode = "EC-1042-01",
            productTitle = sampleProduct.title,
            amountToman = sampleProduct.priceToman,
            gatewayType = "زرین‌پال",
            eventType = FinancialEventEntity.EVENT_PAYMENT_REQUESTED,
            financeStatus = FinancialEventEntity.STATUS_INCOMPLETE_INFO
        )
        assertEquals(FinancialEventEntity.STATUS_INCOMPLETE_INFO, reqEv.financeStatus)
        assertTrue(reqEv.trackingCode.startsWith("REQ-"))

        val linkEv = store.recordFinancialEvent(
            chatId = chatId,
            customerCode = customerCode,
            customerName = "مهدی کریمی",
            orderCode = "EC-1042-01",
            productTitle = sampleProduct.title,
            amountToman = sampleProduct.priceToman,
            gatewayType = "کارت‌به‌کارت",
            eventType = FinancialEventEntity.EVENT_LINK_OR_CARD_SENT,
            financeStatus = FinancialEventEntity.STATUS_AWAITING_PAYMENT
        )
        assertEquals(FinancialEventEntity.STATUS_AWAITING_PAYMENT, linkEv.financeStatus)

        val receiptEv = store.recordFinancialEvent(
            chatId = chatId,
            customerCode = customerCode,
            customerName = "مهدی کریمی",
            orderCode = "EC-1042-01",
            productTitle = sampleProduct.title,
            amountToman = sampleProduct.priceToman,
            gatewayType = "رسید بانکی",
            eventType = FinancialEventEntity.EVENT_RECEIPT_SUBMITTED,
            financeStatus = FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP,
            receiptPhotoUrl = "file:///tmp/receipt_1042.jpg",
            receiptFileId = "bale_file_123"
        )
        assertFalse(receiptEv.receiptApproved)

        // Manual status update
        store.updateFinancialStatus(reqEv.id, FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP)
        val reloadedReq = db.financialEventDao().getById(reqEv.id)
        assertEquals(FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP, reloadedReq?.financeStatus)

        // Manager approves receipt -> marks receipt approved + PAID, creates PAYMENT_SUCCEEDED, promotes CRM funnel
        val succeeded = store.approveReceiptAndMarkPaid(receiptEv.id)
        assertNotNull(succeeded)
        assertEquals(FinancialEventEntity.EVENT_PAYMENT_SUCCEEDED, succeeded!!.eventType)
        assertEquals(FinancialEventEntity.STATUS_PAID, succeeded.financeStatus)
        assertTrue(succeeded.receiptApproved)

        val updatedReceipt = db.financialEventDao().getById(receiptEv.id)
        assertTrue(updatedReceipt!!.receiptApproved)
        assertEquals(FinancialEventEntity.STATUS_PAID, updatedReceipt.financeStatus)

        val crmMeta = store.getCrmMeta(chatId)
        assertEquals(CrmCustomerMetaEntity.STAGE_PAID_CUSTOMER, crmMeta.funnelStage)
        assertEquals(100, crmMeta.hotnessScore)
        assertEquals(4, store.getAllFinancialEventsOnce().size)
    }

    @Test
    fun crmMeta_tracksViewedProducts_sanitizesSensitiveNotes_andPersistsFunnel() = runBlocking {
        val chatId = "chat_crm_1"
        store.recordViewedProduct(chatId, "کیف اداری چرم گاوی امپراطور")
        store.recordViewedProduct(chatId, "کفش آکسفورد کلاسیک")
        store.recordViewedProduct(chatId, "کیف اداری چرم گاوی امپراطور") // duplicate should move to top without duplicating

        val afterViews = store.getCrmMeta(chatId)
        val viewed = FinanceCrmFollowUpStore.parseStringListJson(afterViews.viewedProductsJson)
        assertEquals(listOf("کیف اداری چرم گاوی امپراطور", "کفش آکسفورد کلاسیک"), viewed)
        assertEquals(CrmCustomerMetaEntity.STAGE_PRODUCT_INTEREST, afterViews.funnelStage)

        // Sensitive mobile/card numbers in manager note must be masked
        store.saveManagerNoteAndMeta(
            chatId = chatId,
            funnelStage = CrmCustomerMetaEntity.STAGE_ORDER_INTAKE,
            hotnessScore = 78,
            managerNotes = "تماس با 09123456789 و کارت 6037997112345678",
            birthdayOptIn = true
        )
        val saved = store.getCrmMeta(chatId)
        assertEquals(CrmCustomerMetaEntity.STAGE_ORDER_INTAKE, saved.funnelStage)
        assertEquals(78, saved.hotnessScore)
        assertTrue(saved.birthdayOptIn)
        assertFalse(saved.managerNotes.contains("09123456789"))
        assertFalse(saved.managerNotes.contains("6037997112345678"))
    }

    @Test
    fun followUpConfig_defaultsAndCustomIntervals() {
        val defaults = FollowUpSettings()
        assertEquals(listOf(5L, 30L, 180L, 1_440L, 2_880L, 5_760L, 10_080L), defaults.intervalsMinutes)
        assertEquals(7, defaults.effectiveMaxReminders())
        assertEquals(5L, defaults.delayMinutesForStep(0))
        assertEquals(10_080L, defaults.delayMinutesForStep(6))
        assertEquals(null, defaults.delayMinutesForStep(7))

        val parsed = FollowUpSettings.parseIntervalsCsv("۱۰, ۴۵, ۱۲۰")
        assertEquals(listOf(10L, 45L, 120L, 1_440L, 2_880L, 5_760L, 10_080L), parsed)
        val custom = FollowUpSettings(enabled = true, maxReminders = 3, intervalsMinutes = parsed)
        assertEquals(3, custom.effectiveMaxReminders())
        assertEquals(10L, custom.delayMinutesForStep(0))
        assertEquals(120L, custom.delayMinutesForStep(2))
        assertEquals(null, custom.delayMinutesForStep(3))
    }

    @Test
    fun claimGuard_blocksFabricatedScarcityUrgencyAndRepetition() {
        assertTrue(FollowUpClaimGuard.containsFabricatedClaim("فقط ۱ عدد باقی مونده، سریع بخرید"))
        assertTrue(FollowUpClaimGuard.containsFabricatedClaim("فردا گرون میشه، همین الان سفارش بدید"))
        assertTrue(FollowUpClaimGuard.containsFabricatedClaim("تخفیف فقط تا امشب فعاله!"))
        assertTrue(FollowUpClaimGuard.containsFabricatedClaim("عجله کنید تا تموم نشده"))

        val honestMsg = "سلام سارا عزیز، درباره کیف اداری چرم گاوی اگر درباره ابعاد یا رنگ‌بندی سوالی دارید خوشحال می‌شم راهنمایی‌تون کنم."
        assertFalse(FollowUpClaimGuard.containsFabricatedClaim(honestMsg))

        val sanitized = FollowUpClaimGuard.sanitizeOrFallback(
            candidate = "فقط ۲ عدد باقی مونده و فردا گرون میشه!",
            stepIndex = 0,
            customerName = "سارا",
            productContext = sampleProduct.title,
            matchingProduct = sampleProduct,
            shopName = "امپراطور چرم",
            previousMessages = emptyList()
        )
        assertFalse(FollowUpClaimGuard.containsFabricatedClaim(sanitized))
        assertTrue(sanitized.contains(sampleProduct.title))

        // Repetition check: if candidate matches a previous reminder, guard switches to a fresh step variant
        val nonRepetitive = FollowUpClaimGuard.sanitizeOrFallback(
            candidate = sanitized,
            stepIndex = 1,
            customerName = "سارا",
            productContext = sampleProduct.title,
            matchingProduct = sampleProduct,
            shopName = "امپراطور چرم",
            previousMessages = listOf(sanitized)
        )
        assertFalse(nonRepetitive == sanitized)
        assertFalse(FollowUpClaimGuard.containsFabricatedClaim(nonRepetitive))
    }

    @Test
    fun followUpEngine_sendsThroughOutboundGuard_advancesSteps_andStopsImmediatelyOnReplyOrPurchaseOrManual() = runBlocking {
        val sentCounter = AtomicInteger(0)
        val capturedBodies = mutableListOf<String>()
        val outboundGuard = OutboundGuard(dedupeWindowMs = 60_000L)
        val baleService = createMockBaleService(sentCounter, capturedBodies, outboundGuard)
        val aiRepo = LeatherAiRepository()

        val generatedByStep = listOf(
            "سلام علی عزیز، درباره کیف اداری چرم گاوی امپراطور اگر سوالی درباره جزئیات دوخت یا رنگ‌بندی دارید در خدمتم.",
            "سلام علی عزیز، برای انتخاب دقیق‌تر کیف اداری چرم گاوی می‌تونم ابعاد داخلی لپ‌تاپ‌خور رو براتون بفرستم."
        )

        val engine = FollowUpEngine(
            store = store,
            baleService = baleService,
            aiRepository = aiRepo,
            customMessageGenerator = { req -> generatedByStep.getOrNull(req.stepIndex) }
        )

        val settings = BotSettings(
            botToken = validBotToken,
            shopName = "امپراطور چرم",
            followUpEnabled = true,
            followUpMaxCount = 2,
            followUpIntervalsMinutesCsv = "5,30"
        )

        val t0 = 1_750_000_000_000L
        engine.scheduleAfterBotReply(
            chatId = "chat_fu_1",
            customerCode = "EC-3001",
            customerName = "علی",
            productContext = sampleProduct.title,
            settings = settings,
            nowEpochMs = t0
        )

        // Not due yet at t0 + 2 min
        val earlyRun = engine.processDueFollowUps(settings, listOf(sampleProduct), nowEpochMs = t0 + 2 * 60_000L)
        assertEquals(0, earlyRun.sentCount)
        assertEquals(0, sentCounter.get())

        // Due at t0 + 6 min -> sends step 0 via OutboundGuard
        val run1 = engine.processDueFollowUps(settings, listOf(sampleProduct), nowEpochMs = t0 + 6 * 60_000L)
        assertEquals(1, run1.sentCount)
        assertEquals(1, sentCounter.get())
        val afterStep0 = store.getFollowUpSchedule("chat_fu_1")!!
        assertEquals(1, afterStep0.stepIndex)
        assertEquals(1, afterStep0.sentCount)
        assertEquals(FollowUpScheduleEntity.STATUS_ACTIVE, afterStep0.status)

        // Due at step 1 (+30 min later) -> sends step 1 and marks COMPLETED because maxCount == 2
        val run2 = engine.processDueFollowUps(settings, listOf(sampleProduct), nowEpochMs = t0 + 40 * 60_000L)
        assertEquals(1, run2.sentCount)
        assertEquals(1, run2.completedCount)
        assertEquals(2, sentCounter.get())
        assertEquals(FollowUpScheduleEntity.STATUS_COMPLETED, store.getFollowUpSchedule("chat_fu_1")?.status)

        // Immediate stop on customer reply
        engine.scheduleAfterBotReply("chat_fu_2", "EC-3002", "رضا", sampleProduct.title, settings, t0)
        engine.stopOnCustomerReply("chat_fu_2")
        assertEquals(FollowUpScheduleEntity.STATUS_STOPPED_BY_CUSTOMER_REPLY, store.getFollowUpSchedule("chat_fu_2")?.status)
        val afterReplyRun = engine.processDueFollowUps(settings, listOf(sampleProduct), nowEpochMs = t0 + 10 * 60_000L)
        assertEquals(0, afterReplyRun.sentCount)

        // Immediate stop on purchase completed
        engine.scheduleAfterBotReply("chat_fu_3", "EC-3003", "مریم", sampleProduct.title, settings, t0)
        engine.stopOnPurchaseCompleted("chat_fu_3")
        assertEquals(FollowUpScheduleEntity.STATUS_STOPPED_BY_PURCHASE, store.getFollowUpSchedule("chat_fu_3")?.status)

        // Immediate stop manually from CRM panel
        engine.scheduleAfterBotReply("chat_fu_4", "EC-3004", "نگار", sampleProduct.title, settings, t0)
        engine.stopManually("chat_fu_4")
        assertEquals(FollowUpScheduleEntity.STATUS_STOPPED_MANUALLY, store.getFollowUpSchedule("chat_fu_4")?.status)

        // OutboundGuard dedupe verification: identical message to same chatId within dedupe window is suppressed (0 extra HTTP calls)
        val dupText = generatedByStep[0]
        val beforeDupCalls = sentCounter.get()
        val firstRes = baleService.sendMessage(validBotToken, "chat_guard_test", dupText, bypassDedupe = false)
        assertTrue(firstRes.isSuccess)
        assertEquals(beforeDupCalls + 1, sentCounter.get())
        val secondRes = baleService.sendMessage(validBotToken, "chat_guard_test", dupText, bypassDedupe = false)
        assertTrue(secondRes.isSuccess)
        assertEquals(beforeDupCalls + 1, sentCounter.get()) // blocked by OutboundGuard without hitting network!
    }

    @Test
    fun jalaliBirthdayEngine_respectsPermissionAndSendsOncePerJalaliYear() = runBlocking {
        // Pick a deterministic Gregorian date: 2026-03-21 12:00 Asia/Tehran == 1405/01/01 (Nowruz!)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran")).apply {
            set(2026, Calendar.MARCH, 21, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowruz1405Ms = cal.timeInMillis
        val jalaliToday = JalaliCalendarUtil.epochMsToJalali(nowruz1405Ms)
        assertEquals(1405, jalaliToday.year)
        assertEquals(1, jalaliToday.month)
        assertEquals(1, jalaliToday.day)

        // Same day = 0 days, 3 days later (01/04) = 3 days
        assertEquals(0 to 1405, JalaliCalendarUtil.daysUntilNextJalaliBirthday("1370/01/01", nowruz1405Ms))
        assertEquals(3 to 1405, JalaliCalendarUtil.daysUntilNextJalaliBirthday("1372/01/04", nowruz1405Ms))

        // Esfand -> Farvardin wrap: 2026-03-19 12:00 Asia/Tehran == 1404/12/28 -> birthday on 01/01 is 2 days away in 1405
        val esfandCal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran")).apply {
            set(2026, Calendar.MARCH, 19, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val wrapProximity = JalaliCalendarUtil.daysUntilNextJalaliBirthday("1375/01/01", esfandCal.timeInMillis)
        assertNotNull(wrapProximity)
        assertEquals(1405, wrapProximity!!.second)
        assertTrue(wrapProximity.first in 1..3)

        // Create two customers with upcoming birthday 1372/01/03 (2 days from 1405/01/01):
        // Customer A opted in, Customer B did NOT opt in
        customerOrderStore.saveCustomer(
            CustomerRecord(
                chatId = "chat_bday_optin",
                customerCode = "EC-4001",
                fullName = "سارا احمدی",
                baleUsername = "sara_a",
                mobile = "09120001111",
                birthDateJalali = "1372/01/03"
            )
        )
        store.setBirthdayOptIn("chat_bday_optin", true)

        customerOrderStore.saveCustomer(
            CustomerRecord(
                chatId = "chat_bday_no_perm",
                customerCode = "EC-4002",
                fullName = "پویا نادری",
                baleUsername = "pouya_n",
                mobile = "09120002222",
                birthDateJalali = "1372/01/03"
            )
        )
        store.setBirthdayOptIn("chat_bday_no_perm", false)

        val sentCounter = AtomicInteger(0)
        val baleService = createMockBaleService(sentCounter)
        val engine = BirthdayReminderEngine(
            customerOrderStore = customerOrderStore,
            financeCrmStore = store,
            baleService = baleService,
            aiRepository = LeatherAiRepository(),
            customGreetingGenerator = { req ->
                "🎂 سلام ${req.customerName} عزیز، پیشاپیش زادروزتون مبارک! از طرف ${req.shopName} بهترین‌ها رو براتون آرزو می‌کنیم."
            }
        )

        // 1. Feature disabled -> sends nothing
        val disabledSettings = BotSettings(
            botToken = validBotToken,
            shopName = "امپراطور چرم",
            birthdayReminderEnabled = false,
            birthdayReminderDaysBefore = 3
        )
        val disabledSummary = engine.processUpcomingBirthdays(disabledSettings, listOf(sampleProduct), nowruz1405Ms)
        assertEquals(0, disabledSummary.sentGreetings)
        assertEquals(0, sentCounter.get())

        // 2. Feature enabled -> sends ONLY to opted-in customer, skips no-permission customer
        val enabledSettings = disabledSettings.copy(birthdayReminderEnabled = true)
        val run1 = engine.processUpcomingBirthdays(enabledSettings, listOf(sampleProduct), nowruz1405Ms)
        assertEquals(2, run1.scannedCustomers)
        assertEquals(1, run1.sentGreetings)
        assertEquals(1, run1.skippedNoPermission)
        assertEquals(1, sentCounter.get())
        assertEquals(1405, store.getCrmMeta("chat_bday_optin").lastBirthdayWishJalaliYear)

        // 3. Running again in the same Jalali year -> idempotent (does NOT send a second greeting)
        val run2 = engine.processUpcomingBirthdays(enabledSettings, listOf(sampleProduct), nowruz1405Ms)
        assertEquals(0, run2.sentGreetings)
        assertEquals(1, sentCounter.get())
    }
}
