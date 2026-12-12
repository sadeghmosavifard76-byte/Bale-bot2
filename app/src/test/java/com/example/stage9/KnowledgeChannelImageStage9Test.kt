package com.example.stage9

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiRequestConfig
import com.example.ai.CustomerIntentAnalyzer
import com.example.ai.GapGptClient
import com.example.ai.KnowledgeIngestAction
import com.example.ai.KnowledgeMatcher
import com.example.ai.KnowledgeOrganizerEngine
import com.example.ai.LeatherAiRepository
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.PendingChannelProductStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.model.AiProvider
import com.example.data.remote.BaleBotService
import com.example.data.remote.OutboundGuard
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KnowledgeChannelImageStage9Test {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase
    private lateinit var kbStore: KnowledgeBaseStore
    private lateinit var organizer: KnowledgeOrganizerEngine

    private val validBotToken = "123456789:AABBCCDDEEFFGGHHIIJJKKLLMMNNOOPPQQR"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        kbStore = KnowledgeBaseStore(
            folderDao = db.knowledgeFolderDao(),
            itemDao = db.knowledgeItemDao()
        )
        organizer = KnowledgeOrganizerEngine(
            store = kbStore,
            aiRepository = null
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun folderedKnowledgeBase_categorizes_mergesDuplicates_updatesContradictions_andInjectsIntoPrompt() = runBlocking {
        // 1. Default 9 folders seeded automatically
        val folders = kbStore.ensureDefaultFolders()
        assertEquals(9, folders.size)
        assertTrue(folders.any { it.id == KnowledgeFolderEntity.ID_SHIPPING })
        assertTrue(folders.any { it.id == KnowledgeFolderEntity.ID_WARRANTY })
        assertTrue(folders.any { it.id == KnowledgeFolderEntity.ID_CARE })

        // 2. First shipping training -> routed to shipping folder, version 1
        val first = organizer.ingestTraining(
            rawText = "ارسال سفارش‌ها به سراسر ایران با پست پیشتاز و تیپاکس در ۲ روز کاری انجام می‌شود.",
            sourceType = KnowledgeItemEntity.SOURCE_TEXT,
            nowMs = 1_750_000_000_000L
        )
        assertEquals(KnowledgeIngestAction.CREATED_NEW, first.action)
        assertEquals(KnowledgeFolderEntity.ID_SHIPPING, first.folder.id)
        assertEquals(1, first.item.version)

        // 3. Near-duplicate training -> merged cleanly without duplicating rows
        val duplicate = organizer.ingestTraining(
            rawText = "ارسال سفارش‌ها به سراسر ایران با پست پیشتاز و تیپاکس در ۲ روز کاری انجام می‌شود",
            sourceType = KnowledgeItemEntity.SOURCE_VOICE,
            nowMs = 1_750_000_100_000L
        )
        assertEquals(KnowledgeIngestAction.MERGED_DUPLICATE, duplicate.action)
        assertEquals(1, kbStore.getAllItemsOnce().size)

        // 4. Contradictory newer policy -> updates existing item with version + 1
        val contradiction = organizer.ingestTraining(
            rawText = "ارسال سفارش‌ها به سراسر ایران با تیپاکس رایگان در ۱ روز کاری انجام می‌شود.",
            sourceType = KnowledgeItemEntity.SOURCE_TEXT,
            nowMs = 1_750_000_200_000L
        )
        assertEquals(KnowledgeIngestAction.UPDATED_CONTRADICTION, contradiction.action)
        assertEquals(1, kbStore.getAllItemsOnce().size)
        assertTrue("Contradiction must increment version", contradiction.item.version >= 2)
        assertTrue(contradiction.item.content.contains("۱ روز کاری"))

        // 5. Custom folder creation + move + edit
        val customFolder = kbStore.createOrFindFolder("سفارش‌های سازمانی")
        assertFalse(customFolder.isSystem)
        kbStore.moveItem(contradiction.item.id, customFolder.id)
        val edited = kbStore.editItem(
            id = contradiction.item.id,
            title = "قانون جدید ارسال سریع",
            content = "ارسال سفارش‌ها در ۱ روز کاری با تیپاکس رایگان انجام می‌شود.",
            folderId = customFolder.id,
            keywords = "ارسال، تیپاکس، رایگان"
        )
        assertNotNull(edited)
        assertEquals(contradiction.item.version + 1, edited!!.version)

        // 6. KnowledgeMatcher injects newest foldered knowledge at Priority 1
        val enabledEntries = kbStore.getEnabledEntriesOnce()
        val bundle = KnowledgeMatcher.matchContext(
            customerMessage = "ارسال با تیپاکس چند روز طول میکشه؟",
            analysis = CustomerIntentAnalyzer.analyze("ارسال با تیپاکس چند روز طول میکشه؟"),
            trainingItems = emptyList(),
            catalogProducts = emptyList(),
            folderedEntries = enabledEntries
        )
        assertTrue(bundle.folderedKnowledgeMatches.isNotEmpty())
        val promptCtx = bundle.toPromptContext(shopName = "بازویار چرم", singleCustomerHistory = "")
        assertTrue(promptCtx.contains("اولویت ۱ — پایگاه دانش پوشه‌بندی‌شده مدیر فروشگاه"))
        assertTrue(promptCtx.contains("نسخه v${edited.version}"))
        assertTrue(promptCtx.contains("۱ روز کاری"))
    }

    @Test
    fun baleChannelExtraction_requestsAllowedUpdates_parsesEditedPosts_andVerifiesAdminStatus() = runBlocking {
        val capturedRequestBodies = mutableListOf<String>()
        val capturedPaths = mutableListOf<String>()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                capturedPaths.add(path)
                val buf = okio.Buffer()
                req.body?.writeTo(buf)
                capturedRequestBodies.add(buf.readUtf8())

                val json = when {
                    path.endsWith("/getUpdates") -> """
                        {
                          "ok": true,
                          "result": [
                            {
                              "update_id": 501,
                              "channel_post": {
                                "message_id": 88,
                                "date": 1750000000,
                                "chat": {"id": -100777, "title": "کانال چرم بازویار", "username": "bazoyar_leather"},
                                "caption": "کیف دوشی چرم طبیعی عسلی - قیمت ۳,۹۰۰,۰۰۰ تومان",
                                "photo": [{"file_id": "photo_hd_88", "width": 800, "height": 800}]
                              }
                            },
                            {
                              "update_id": 502,
                              "edited_channel_post": {
                                "message_id": 88,
                                "date": 1750000120,
                                "chat": {"id": -100777, "title": "کانال چرم بازویار", "username": "bazoyar_leather"},
                                "caption": "کیف دوشی چرم طبیعی عسلی - قیمت ویژه ۳,۵۰۰,۰۰۰ تومان",
                                "photo": [{"file_id": "photo_hd_88_v2", "width": 800, "height": 800}]
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                    path.endsWith("/getMe") -> """{"ok":true,"result":{"id":99901,"username":"bazoyar_bot","first_name":"بازویار"}}"""
                    path.endsWith("/getChat") -> """{"ok":true,"result":{"id":-100777,"title":"کانال چرم بازویار","username":"bazoyar_leather"}}"""
                    path.endsWith("/getChatMember") -> """{"ok":true,"result":{"status":"administrator","can_post_messages":true,"user":{"id":99901}}}"""
                    else -> """{"ok":true,"result":{}}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()

        val baleService = BaleBotService(
            baseUrl = "https://tapi.bale.ai",
            retryBackoffBaseMs = 1L,
            client = mockClient,
            outboundGuard = OutboundGuard()
        )

        val batch = baleService.getUpdatesBatch(validBotToken, offset = null).toKotlinResult().getOrThrow()
        assertEquals(2, batch.channelPosts.size)
        val originalPost = batch.channelPosts.first { it.updateId == 501L }
        val editedPost = batch.channelPosts.first { it.updateId == 502L }
        assertFalse(originalPost.isEdited)
        assertTrue(editedPost.isEdited)
        assertEquals("photo_hd_88_v2", editedPost.photoFileId)

        // Verify allowed_updates explicitly includes channel_post and edited_channel_post
        val updatesReqBody = capturedRequestBodies.first()
        assertTrue("allowed_updates must include channel_post", updatesReqBody.contains("channel_post"))
        assertTrue("allowed_updates must include edited_channel_post", updatesReqBody.contains("edited_channel_post"))

        // Verify bot admin check & persisted monitor status
        val adminRes = baleService.checkBotAdminInChannel(validBotToken, "@bazoyar_leather").getOrThrow()
        assertEquals(true, adminRes.isBotAdmin)
        assertEquals("-100777", adminRes.chatId)

        val tempStoreFile = File.createTempFile("stage9_channel_store", ".json", context.cacheDir)
        try {
            val store = PendingChannelProductStore(tempStoreFile)
            store.recordAdminCheck(adminRes)
            store.recordChannelPostReceived(editedPost, extractedProductTitle = "کیف دوشی چرم طبیعی عسلی")

            val status = store.channelStatuses.value.firstOrNull()
            assertNotNull(status)
            assertEquals(true, status!!.isBotAdmin)
            assertTrue(status.lastPostWasEdited)
            assertTrue(status.lastPostPreview.contains("۳,۵۰۰,۰۰۰"))
            assertTrue(store.extractionLogs.value.isNotEmpty())
        } finally {
            tempStoreFile.delete()
        }
    }

    @Test
    fun dynamicImageModels_discoversViaListModels_neverUsesHardcodedLegacyModel_andReportsPersian403Error() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val tinyBmp = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
        val pngOut = java.io.ByteArrayOutputStream()
        tinyBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, pngOut)
        val tinyPngB64 = Base64.encodeToString(pngOut.toByteArray(), Base64.NO_WRAP)

        var simulateForbidden = false
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls.add(url)
                if (simulateForbidden) {
                    return@addInterceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("""{"error":{"message":"PERMISSION_DENIED: image generation not enabled"}}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
                val body = when {
                    url.contains("/v1beta/models?pageSize=") -> """
                        {
                          "models": [
                            {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                            {"name":"models/imagen-3.0-generate-002","supportedGenerationMethods":["predict"]},
                            {"name":"models/gemini-2.5-flash-image-preview","supportedGenerationMethods":["generateContent"]}
                          ]
                        }
                    """.trimIndent()
                    url.contains("imagen-3.0-generate-002:predict") -> """
                        {"predictions":[{"bytesBase64Encoded":"$tinyPngB64"}]}
                    """.trimIndent()
                    url.endsWith("/models") -> """
                        {"data":[{"id":"gpt-4o"},{"id":"gpt-image-1"},{"id":"flux-pro-image"}]}
                    """.trimIndent()
                    else -> """{"error":{"message":"unexpected path"}}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()

        val gapClient = GapGptClient(httpClient = mockHttp, enforcePublicHttpsHost = false)
        val aiRepo = LeatherAiRepository(
            httpClient = mockHttp,
            gapGptClient = gapClient,
            geminiApiBaseUrl = "https://mock-gemini.test"
        )

        // 1. Gemini ListModels discovery finds only image-capable models
        val discoveredGemini = aiRepo.fetchAvailableGeminiImageModels("AIzaTestKey123456").getOrThrow()
        assertEquals(listOf("imagen-3.0-generate-002", "gemini-2.5-flash-image-preview"), discoveredGemini)
        assertFalse(discoveredGemini.contains("gemini-2.0-flash-exp-image-generation"))

        // 2. External OpenAI-compatible /models discovery finds image-capable models
        val discoveredExternal = gapClient.fetchAvailableImageModels(
            AiRequestConfig(
                provider = AiProvider.GAPGPT,
                gapGptApiKey = "sk-test-1234",
                gapGptBaseUrl = "https://mock-gapgpt.test/v1"
            )
        ).getOrThrow()
        assertEquals(listOf("gpt-image-1", "flux-pro-image"), discoveredExternal)

        // 3. Dedicated aiConfig.imageModel is honored independently from text model (primaryModelName)
        val bitmap = aiRepo.generateLeatherStudioImage(
            subjectPrompt = "کیف اداری چرم گاوی عسلی دست‌دوز",
            aiConfig = AiRequestConfig(
                provider = AiProvider.FIREBASE_GEMINI,
                primaryModelName = "gemini-4-hydrogen",
                imageModel = "imagen-3.0-generate-002",
                customGeminiApiKey = "AIzaTestKey123456"
            )
        )
        assertNotNull(bitmap)
        assertTrue(requestedUrls.any { it.contains("imagen-3.0-generate-002:predict") })
        assertTrue(
            "Hardcoded gemini-2.0-flash-exp-image-generation must NEVER be called",
            requestedUrls.none { it.contains("gemini-2.0-flash-exp-image-generation") }
        )

        // 4. 403 permission error produces explicit user-friendly Persian diagnostic
        simulateForbidden = true
        val err = runCatching {
            aiRepo.generateLeatherStudioImage(
                subjectPrompt = "کیف چرم مشکی",
                aiConfig = AiRequestConfig(
                    provider = AiProvider.FIREBASE_GEMINI,
                    imageModel = "imagen-3.0-generate-002",
                    customGeminiApiKey = "AIzaTestKey123456"
                )
            )
        }.exceptionOrNull()
        assertNotNull(err)
        assertTrue(err!!.message.orEmpty().contains("دسترسی ندارد"))
    }
}
