package com.example.data.local

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.BuildConfig
import com.example.util.SecretMasker
import com.example.ai.PersianTtsTextNormalizer
import com.example.ai.TtsProvider
import com.example.ai.TtsSynthesisResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceAudioHelper"

data class VoiceSynthesisFileResult(
    val file: File,
    val provider: TtsProvider,
    val model: String,
    val voiceName: String,
    val format: String,
    val chunkCount: Int = 1
)

/**
 * Manages:
 * 1) AAC/M4A voice recording saved strictly inside app-internal storage with preview support
 * 2) Jetpack Media3 ExoPlayer audio playback (URLs and local files)
 * 3) Persian TTS playback & synthesis
 * 4) Periodic internal media cache cleanup (age + size budget)
 */
class VoiceAudioHelper(private val appContext: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mediaRootDir = File(appContext.filesDir, "charmyar_media")
    private val recordingsDir = File(mediaRootDir, "recordings")
    private val downloadsDir = File(mediaRootDir, "downloads")

    private var recorder: MediaRecorder? = null
    private var currentRecordFile: File? = null
    private var pendingPreviewFile: File? = null
    private var exoPlayer: ExoPlayer? = null

    init {
        ensureMediaDirs()
    }

    private fun ensureMediaDirs() {
        runCatching {
            if (!recordingsDir.exists()) recordingsDir.mkdirs()
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
        }
    }

    fun getPendingPreviewFile(): File? =
        pendingPreviewFile?.takeIf { it.exists() && it.length() > 512L }

    @Synchronized
    fun startRecording(): Result<File> = runCatching {
        ensureMediaDirs()
        stopRecordingInternal(discard = true)
        discardRecordedPreview()
        val outFile = File(recordingsDir, "bale_voice_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64_000)
            setAudioSamplingRate(22_050)
            setOutputFile(outFile.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        currentRecordFile = outFile
        outFile
    }.onFailure {
        if (BuildConfig.DEBUG) Log.e(TAG, "Failed to start voice recording", it)
        stopRecordingInternal(discard = true)
    }

    /** Stops recording and holds the AAC/M4A file for pre-send listening preview. */
    @Synchronized
    fun stopRecordingForPreview(): File? {
        val file = stopRecordingInternal(discard = false)
        pendingPreviewFile = file
        return file
    }

    @Synchronized
    fun stopRecording(discard: Boolean = false): File? {
        val file = stopRecordingInternal(discard)
        if (discard) {
            discardRecordedPreview()
        } else {
            pendingPreviewFile = file
        }
        return file
    }

    @Synchronized
    fun consumePendingPreviewFile(): File? {
        val file = getPendingPreviewFile()
        pendingPreviewFile = null
        return file
    }

    @Synchronized
    fun discardRecordedPreview() {
        stopPlayback()
        pendingPreviewFile?.let { f -> runCatching { f.delete() } }
        pendingPreviewFile = null
    }

    private fun stopRecordingInternal(discard: Boolean): File? {
        val file = currentRecordFile
        val mr = recorder
        recorder = null
        currentRecordFile = null
        if (mr != null) {
            runCatching { mr.stop() }
            runCatching { mr.reset() }
            runCatching { mr.release() }
        }
        if (discard) {
            file?.delete()
            return null
        }
        return file?.takeIf { it.exists() && it.length() > 512L }
    }

    /** Saves downloaded customer voice/media bytes strictly inside app-internal storage. */
    fun saveDownloadedMedia(prefix: String, extension: String, bytes: ByteArray): File {
        ensureMediaDirs()
        val safeExt = extension.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "ogg" }
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "").take(24).ifBlank { "media" }
        val target = File(downloadsDir, "${safePrefix}_${System.currentTimeMillis()}.$safeExt")
        val canonicalBase = downloadsDir.canonicalPath + File.separator
        require(target.canonicalPath.startsWith(canonicalBase)) {
            "Media target escaped internal downloads directory"
        }
        target.writeBytes(bytes)
        return target
    }

    /**
     * Periodically cleans up old recordings/downloads in internal app storage
     * (removes files older than maxAgeDays and trims oldest files if total exceeds maxTotalBytes).
     */
    fun cleanupOldMediaFiles(
        maxAgeDays: Long = 7L,
        maxTotalBytes: Long = 50L * 1024L * 1024L,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        ensureMediaDirs()
        val activePaths = setOfNotNull(
            currentRecordFile?.absolutePath,
            pendingPreviewFile?.absolutePath
        )
        val cutoffMs = nowMs - maxAgeDays * 24L * 60L * 60L * 1000L
        var deletedCount = 0

        val allFiles = (recordingsDir.listFiles()?.toList().orEmpty() + downloadsDir.listFiles()?.toList().orEmpty())
            .filter { it.isFile && it.absolutePath !in activePaths }
            .sortedBy { it.lastModified() }
            .toMutableList()

        val iterator = allFiles.iterator()
        while (iterator.hasNext()) {
            val f = iterator.next()
            if (f.lastModified() < cutoffMs) {
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    deletedCount++
                    iterator.remove()
                }
            }
        }

        var totalBytes = allFiles.sumOf { it.length() }
        for (f in allFiles) {
            if (totalBytes <= maxTotalBytes) break
            val size = f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) {
                totalBytes -= size
                deletedCount++
            }
        }
        return deletedCount
    }

    /**
     * Plays remote HTTP/HTTPS audio URLs or local internal M4A/OGG/WAV files via Jetpack Media3 ExoPlayer.
     */
    fun playUrlOrFile(
        source: String,
        onComplete: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val runOnMain = Runnable {
            stopExoPlayerInternal()
            runCatching { tts?.stop() }
            try {
                val mediaUri = if (source.startsWith("http://") || source.startsWith("https://") || source.startsWith("content://") || source.startsWith("file://")) {
                    Uri.parse(source)
                } else {
                    Uri.fromFile(File(source))
                }
                val attrs = AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build()

                val player = ExoPlayer.Builder(appContext).build().apply {
                    setAudioAttributes(attrs, true)
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) {
                                stopExoPlayerInternal()
                                onComplete()
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            if (BuildConfig.DEBUG) Log.w(TAG, "Media3 playback error: ${error.errorCodeName}")
                            stopExoPlayerInternal()
                            onError("پخش فایل صوتی با Media3 با خطا مواجه شد.")
                        }
                    })
                    setMediaItem(MediaItem.fromUri(mediaUri))
                    prepare()
                    playWhenReady = true
                }
                exoPlayer = player
            } catch (e: Exception) {
                val safeMsg = SecretMasker.safeMessage(e, "امکان پخش صوت وجود ندارد.")
                if (BuildConfig.DEBUG) Log.e(TAG, "Media3 playback init error: $safeMsg")
                stopExoPlayerInternal()
                onError(safeMsg)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runOnMain.run()
        } else {
            mainHandler.post(runOnMain)
        }
    }

    fun stopPlayback() {
        val runOnMain = Runnable {
            stopExoPlayerInternal()
            runCatching { tts?.stop() }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runOnMain.run()
        } else {
            mainHandler.post(runOnMain)
        }
    }

    private fun stopExoPlayerInternal() {
        runCatching { exoPlayer?.stop() }
        runCatching { exoPlayer?.release() }
        exoPlayer = null
    }

    private var tts: TextToSpeech? = null
    private var ttsReadyDeferred = CompletableDeferred<Boolean>()
    private var ttsInitialized = false
    @Volatile
    private var hasPersianLocale: Boolean = false

    fun isPersianDeviceTtsAvailable(): Boolean = hasPersianLocale

    private suspend fun ensureTtsReady(): Boolean {
        if (ttsInitialized && ttsReadyDeferred.isCompleted) {
            return ttsReadyDeferred.await()
        }
        ttsInitialized = true
        ttsReadyDeferred = CompletableDeferred()
        withContext(Dispatchers.Main) {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts
                    if (engine != null) {
                        val faResult = engine.setLanguage(Locale.forLanguageTag("fa-IR"))
                        hasPersianLocale =
                            faResult != TextToSpeech.LANG_MISSING_DATA &&
                                faResult != TextToSpeech.LANG_NOT_SUPPORTED
                        if (!hasPersianLocale) {
                            val faGeneric = engine.setLanguage(Locale.forLanguageTag("fa"))
                            hasPersianLocale =
                                faGeneric != TextToSpeech.LANG_MISSING_DATA &&
                                    faGeneric != TextToSpeech.LANG_NOT_SUPPORTED
                        }
                        if (!hasPersianLocale) {
                            engine.setLanguage(Locale.getDefault())
                        }
                        engine.setSpeechRate(0.95f)
                    }
                    ttsReadyDeferred.complete(true)
                } else {
                    hasPersianLocale = false
                    ttsReadyDeferred.complete(false)
                }
            }
        }
        return withTimeoutOrNull(4_000L) { ttsReadyDeferred.await() } ?: false
    }

    suspend fun speakShortAdvice(
        text: String,
        onComplete: () -> Unit = {}
    ): Boolean {
        val clean = sanitizeForSpeech(text)
        if (clean.isBlank()) return false
        val ready = ensureTtsReady()
        if (!ready || !hasPersianLocale) return false
        val utteranceId = "speak_${System.currentTimeMillis()}"
        return withContext(Dispatchers.Main) {
            val engine = tts ?: return@withContext false
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == utteranceId) onComplete()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) onComplete()
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId) onComplete()
                }
            })
            engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId) == TextToSpeech.SUCCESS
        }
    }

    /**
     * Converts Persian text to a real playable voice file (preferring genuine OGG/Opus `.ogg` with `OggS` magic)
     * stored in app-internal storage.
     * - Uses full Persian normalization without mid-sentence truncation.
     * - NEVER falls back to Android on-device `TextToSpeech` for customer replies unless `allowDeviceTtsFallback == true`.
     */
    suspend fun synthesizePersianSpeechToFile(
        text: String,
        cloudSynthesizer: suspend (String) -> Result<TtsSynthesisResult>,
        allowDeviceTtsFallback: Boolean = false
    ): Result<VoiceSynthesisFileResult> = withContext(Dispatchers.IO) {
        ensureMediaDirs()
        val clean = sanitizeForSpeech(text)
        if (clean.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("متن برای تبدیل به صوت خالی است."))
        }

        val cloudResult = runCatching { cloudSynthesizer(clean) }.getOrElse { Result.failure(it) }
        val synth = cloudResult.getOrNull()
        if (synth != null && synth.audioBytes.size > 128) {
            val savedFileAndFormat = persistAsOggOpusOrFallbackContainer(synth)
            if (savedFileAndFormat != null) {
                val (file, format) = savedFileAndFormat
                return@withContext Result.success(
                    VoiceSynthesisFileResult(
                        file = file,
                        provider = synth.provider,
                        model = synth.model,
                        voiceName = synth.voiceName,
                        format = format,
                        chunkCount = synth.chunkCount
                    )
                )
            }
            return@withContext Result.failure(IllegalStateException("ذخیره فایل صوتی تولیدشده ناموفق بود."))
        }

        val cloudErr = cloudResult.exceptionOrNull()?.message
            ?: "تولید صوت با سرویس انتخابی ناموفق بود."

        if (allowDeviceTtsFallback) {
            val localFile = synthesizeAdviceToAudioFile(clean)
            if (localFile != null) {
                val oggTarget = File(downloadsDir, "device_voice_${System.currentTimeMillis()}.ogg")
                val wavBytes = runCatching { localFile.readBytes() }.getOrNull()
                val extracted = wavBytes?.let { OggOpusAudioTranscoder.extractPcmFromWav(it) }
                val finalFile = if (extracted != null && OggOpusAudioTranscoder.encodePcm16ToOggOpus(
                        pcmBytes = extracted.first,
                        sampleRate = extracted.second.sampleRate,
                        channels = extracted.second.channels,
                        outputFile = oggTarget
                    )
                ) {
                    runCatching { localFile.delete() }
                    oggTarget to "ogg"
                } else {
                    localFile to "wav"
                }
                return@withContext Result.success(
                    VoiceSynthesisFileResult(
                        file = finalFile.first,
                        provider = TtsProvider.FIREBASE_GEMINI,
                        model = "android-device-tts",
                        voiceName = "fa-IR-device",
                        format = finalFile.second,
                        chunkCount = 1
                    )
                )
            }
        }

        Result.failure(IllegalStateException(cloudErr))
    }

    private fun persistAsOggOpusOrFallbackContainer(synth: TtsSynthesisResult): Pair<File, String>? {
        val bytes = synth.audioBytes
        val timestamp = System.currentTimeMillis()

        // 1. Already genuine OGG/Opus (e.g., OpenAI/GapGPT response_format="opus")
        if (OggOpusAudioTranscoder.hasOggMagic(bytes)) {
            val saved = runCatching { saveDownloadedMedia("ai_voice", "ogg", bytes) }.getOrNull()
            if (saved != null && saved.exists() && saved.length() > 128L) return saved to "ogg"
        }

        // 2. Raw PCM16 (from Gemini or multi-chunk OpenAI PCM) -> encode to genuine OGG/Opus (API 29+), else valid RIFF/WAVE
        if (synth.isRawPcm16 || synth.extension.equals("pcm", ignoreCase = true)) {
            val oggTarget = File(downloadsDir, "ai_voice_${timestamp}.ogg")
            if (OggOpusAudioTranscoder.encodePcm16ToOggOpus(
                    pcmBytes = bytes,
                    sampleRate = synth.sampleRate,
                    channels = synth.channels,
                    outputFile = oggTarget
                )
            ) {
                return oggTarget to "ogg"
            }
            val wavBytes = OggOpusAudioTranscoder.wrapPcm16ToWav(
                pcmBytes = bytes,
                sampleRate = synth.sampleRate,
                channels = synth.channels
            )
            val savedWav = runCatching { saveDownloadedMedia("ai_voice", "wav", wavBytes) }.getOrNull()
            if (savedWav != null && savedWav.exists() && savedWav.length() > 128L) return savedWav to "wav"
            return null
        }

        // 3. RIFF/WAVE -> extract PCM and encode to genuine OGG/Opus, else save WAV
        if (OggOpusAudioTranscoder.hasWavMagic(bytes) || synth.extension.equals("wav", ignoreCase = true)) {
            val extracted = OggOpusAudioTranscoder.extractPcmFromWav(bytes)
            if (extracted != null) {
                val oggTarget = File(downloadsDir, "ai_voice_${timestamp}.ogg")
                if (OggOpusAudioTranscoder.encodePcm16ToOggOpus(
                        pcmBytes = extracted.first,
                        sampleRate = extracted.second.sampleRate,
                        channels = extracted.second.channels,
                        outputFile = oggTarget
                    )
                ) {
                    return oggTarget to "ogg"
                }
            }
            val savedWav = runCatching { saveDownloadedMedia("ai_voice", "wav", bytes) }.getOrNull()
            if (savedWav != null && savedWav.exists() && savedWav.length() > 128L) return savedWav to "wav"
            return null
        }

        // 4. Compressed format (e.g. MP3) -> save temp and transcode to OGG/Opus on API 29+, else keep MP3
        val ext = synth.extension.ifBlank { "mp3" }
        val savedOrig = runCatching { saveDownloadedMedia("ai_voice", ext, bytes) }.getOrNull() ?: return null
        val oggTarget = File(downloadsDir, "ai_voice_${timestamp}.ogg")
        if (OggOpusAudioTranscoder.transcodeCompressedFileToOggOpus(savedOrig, oggTarget)) {
            runCatching { savedOrig.delete() }
            return oggTarget to "ogg"
        }
        return if (savedOrig.exists() && savedOrig.length() > 128L) savedOrig to ext else null
    }

    suspend fun synthesizeAdviceToAudioFile(text: String): File? {
        ensureMediaDirs()
        val clean = sanitizeForSpeech(text)
        if (clean.isBlank()) return null
        val ready = ensureTtsReady()
        if (!ready || !hasPersianLocale) return null

        val outFile = File(recordingsDir, "ai_advice_${System.currentTimeMillis()}.wav")
        val utteranceId = "synth_${UUID.randomUUID()}"
        val done = CompletableDeferred<Boolean>()

        withContext(Dispatchers.Main) {
            val engine = tts ?: run {
                done.complete(false)
                return@withContext
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == utteranceId && !done.isCompleted) done.complete(true)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId && !done.isCompleted) done.complete(false)
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId && !done.isCompleted) done.complete(false)
                }
            })
            val params = Bundle()
            val status = engine.synthesizeToFile(clean, params, outFile, utteranceId)
            if (status != TextToSpeech.SUCCESS && !done.isCompleted) {
                done.complete(false)
            }
        }

        val ok = withTimeoutOrNull(12_000L) { done.await() } ?: false
        return if (ok && outFile.exists() && outFile.length() > 1024L) {
            outFile
        } else {
            outFile.delete()
            null
        }
    }

    fun sanitizeForSpeech(raw: String): String =
        PersianTtsTextNormalizer.normalizeForTts(raw)

    fun release() {
        stopRecordingInternal(discard = true)
        discardRecordedPreview()
        stopPlayback()
        runCatching { tts?.shutdown() }
        tts = null
    }
}
