package com.example.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.CharmYarApplication
import com.example.MainActivity
import com.example.R
import com.example.util.SecretMasker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "BalePollingService"
private const val CHANNEL_ID = "charmyar_bale_live_sync"
private const val NOTIFICATION_ID = 4108
private const val LONG_POLL_TIMEOUT_SECONDS = com.example.data.remote.BaleBotService.DEFAULT_LONG_POLL_TIMEOUT_SECONDS
private const val POST_POLL_BREATHER_MS = 250L
private const val ERROR_BACKOFF_BASE_MS = 2_000L

data class PollingServiceState(
    val running: Boolean = false,
    val processedCount: Int = 0,
    val autoRepliedCount: Int = 0,
    val timedOutByAndroid15: Boolean = false,
    val workManagerFallbackActive: Boolean = false,
    val statusNoteFa: String = "",
    val lastErrorFa: String = "",
    val isNetworkAvailable: Boolean = true,
    val queuedOutboundCount: Int = 0,
    val reconnectAttempt: Int = 0,
    val nextRetryDelaySeconds: Int = 0
)

/**
 * Android 14/15 compliant Foreground Service (`foregroundServiceType = dataSync`).
 *
 * Official Android 14 & 15 compliance:
 * - Declares `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` + `foregroundServiceType="dataSync"`.
 * - Implements `onTimeout(startId, fgsType)` for Android 15's 6-hour/24h `dataSync` background limit:
 *   stops foreground & calls `stopSelf(startId)` immediately, persists transparent status for UI,
 *   and schedules continuation via `BaleSyncWorker` (WorkManager).
 * - Monitors real network connectivity via [NetworkConnectivityMonitor] (`ConnectivityManager`),
 *   stays alive during internet outages without tight retry loops, reconnects with exponential backoff,
 *   and flushes queued offline outbound messages strictly through `OutboundGuard`.
 * - Lock-screen privacy: uses `VISIBILITY_SECRET` and NEVER places any customer name, phone,
 *   chat ID, or message content inside notification title or text.
 */
class BalePollingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private var networkObserverJob: Job? = null
    private var networkMonitor: NetworkConnectivityMonitor? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopPollingAndDisablePreference()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildLockScreenSafeNotification(
            processed = _serviceState.value.processedCount,
            replied = _serviceState.value.autoRepliedCount
        )
        runCatching {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }.onFailure { err ->
            if (BuildConfig.DEBUG) {
                Log.e(TAG, "Failed to start foreground service: ${SecretMasker.safeMessage(err)}")
            }
            handleStartBlockedFallback(applicationContext, err)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        _isRunning.value = true
        _serviceState.value = _serviceState.value.copy(
            running = true,
            timedOutByAndroid15 = false,
            workManagerFallbackActive = false,
            statusNoteFa = getString(R.string.notif_bale_sync_text)
        )
        startPollingLoop()
        return START_STICKY
    }

    /**
     * Android 15+ (API 35) `dataSync` 6-hour timeout callback.
     * Must call `stopSelf()` within seconds to avoid `RemoteServiceException`.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleDataSyncTimeout(startId = startId, fgsType = fgsType)
    }

    internal fun handleDataSyncTimeout(
        startId: Int,
        fgsType: Int,
        scheduleWorkFallback: (Context) -> Unit = { BaleSyncWorker.schedulePeriodicFallback(it) }
    ) {
        pollingJob?.cancel()
        pollingJob = null
        _isRunning.value = false

        val noticeFa = "سقف ۶ ساعته سرویس پس‌زمینه dataSync در اندروید ۱۵ تکمیل شد. سرویس به‌صورت ایمن متوقف و ادامه همگام‌سازی به WorkManager سپرده شد؛ با باز کردن برنامه می‌توانید سرویس زنده را دوباره فعال کنید."
        _serviceState.value = _serviceState.value.copy(
            running = false,
            timedOutByAndroid15 = true,
            workManagerFallbackActive = true,
            statusNoteFa = noticeFa
        )

        val container = (application as? CharmYarApplication)?.container
        if (container != null) {
            serviceScope.launch {
                runCatching { container.preferencesRepository.savePollingStatusNote(noticeFa) }
            }
        }

        runCatching { scheduleWorkFallback(applicationContext) }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)

        if (BuildConfig.DEBUG) {
            Log.i(TAG, "Handled dataSync onTimeout(startId=$startId, fgsType=$fgsType) -> WorkManager fallback scheduled")
        }
    }

    override fun onDestroy() {
        pollingJob?.cancel()
        pollingJob = null
        networkObserverJob?.cancel()
        networkObserverJob = null
        networkMonitor?.stop()
        networkMonitor = null
        _isRunning.value = false
        _serviceState.value = _serviceState.value.copy(running = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopPollingAndDisablePreference() {
        pollingJob?.cancel()
        pollingJob = null
        _isRunning.value = false
        _serviceState.value = PollingServiceState(
            running = false,
            statusNoteFa = "سرویس پاسخگوی خودکار توسط کاربر متوقف شد."
        )
        runCatching { BaleSyncWorker.cancelAll(applicationContext) }
        val container = (application as? CharmYarApplication)?.container
        serviceScope.launch {
            if (container != null) {
                val current = container.preferencesRepository.settingsFlow.firstOrNull()
                if (current != null && (current.liveAutoPollingEnabled || current.responderModeEnum() == com.example.data.model.ResponderMode.PHONE)) {
                    container.preferencesRepository.saveResponderMode(com.example.data.model.ResponderMode.SERVER)
                    container.preferencesRepository.saveSettings(
                        current.copy(
                            liveAutoPollingEnabled = false,
                            responderMode = com.example.data.model.ResponderMode.SERVER.name
                        )
                    )
                }
                container.preferencesRepository.savePollingStatusNote("")
            }
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    private fun startPollingLoop() {
        if (pollingJob?.isActive == true) return
        val container = (application as? CharmYarApplication)?.container ?: run {
            stopSelf()
            return
        }

        val monitor = networkMonitor ?: NetworkConnectivityMonitor(applicationContext).also {
            it.start()
            networkMonitor = it
        }

        // Observe ConnectivityManager online/offline state and queued outbound count continuously
        networkObserverJob?.cancel()
        networkObserverJob = serviceScope.launch {
            launch {
                monitor.isOnline.collect { online ->
                    val queued = container.offlineOutboundQueueStore.currentCount
                    val prev = _serviceState.value
                    val note = if (!online) {
                        val qHint = if (queued > 0) " ($queued پیام در صف ارسال مجدد)" else ""
                        "اینترنت قطع است؛ سرویس زنده می‌ماند و به محض وصل شدن اینترنت خودکار ادامه می‌دهد$qHint."
                    } else if (!prev.isNetworkAvailable) {
                        "اینترنت دوباره وصل شد؛ در حال بررسی صف ارسال و دریافت پیام‌های جدید بله…"
                    } else {
                        prev.statusNoteFa
                    }
                    _serviceState.value = prev.copy(
                        isNetworkAvailable = online,
                        queuedOutboundCount = queued,
                        statusNoteFa = note
                    )
                    updateNotification(
                        processed = prev.processedCount,
                        replied = prev.autoRepliedCount,
                        isOnline = online,
                        queuedCount = queued
                    )
                }
            }
            launch {
                container.offlineOutboundQueueStore.queuedMessages.collect { list ->
                    val prev = _serviceState.value
                    if (prev.queuedOutboundCount != list.size) {
                        _serviceState.value = prev.copy(queuedOutboundCount = list.size)
                        updateNotification(
                            processed = prev.processedCount,
                            replied = prev.autoRepliedCount,
                            isOnline = prev.isNetworkAvailable,
                            queuedCount = list.size
                        )
                    }
                }
            }
        }

        // Schedule periodic WorkManager safety watchdog in case the OS terminates the foreground service
        runCatching { BaleSyncWorker.schedulePeriodicWatchdog(applicationContext) }

        pollingJob = serviceScope.launch {
            var totalProcessed = _serviceState.value.processedCount
            var totalAutoReplied = _serviceState.value.autoRepliedCount
            var consecutiveFailures = 0
            runCatching { container.voiceAudioHelper.cleanupOldMediaFiles() }

            while (isActive) {
                var nextDelayMs = POST_POLL_BREATHER_MS
                try {
                    val settings = container.preferencesRepository.settingsFlow.firstOrNull()
                    val failoverActive = container.serverSyncCoordinator.currentState().phoneFailoverActive
                    if (settings == null || !settings.isPhonePollingPermitted(failoverActive)) {
                        _isRunning.value = false
                        _serviceState.value = _serviceState.value.copy(running = false)
                        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                        stopSelf()
                        break
                    }

                    // Stay alive cleanly without hammering sockets when internet is offline
                    if (!monitor.refreshNow()) {
                        val queued = container.offlineOutboundQueueStore.currentCount
                        val qHint = if (queued > 0) " • $queued پیام در صف ارسال مجدد" else ""
                        _serviceState.value = _serviceState.value.copy(
                            running = true,
                            isNetworkAvailable = false,
                            queuedOutboundCount = queued,
                            nextRetryDelaySeconds = 0,
                            statusNoteFa = "اینترنت قطع است؛ سرویس زنده است و پس از وصل شدن اینترنت خودکار ادامه می‌دهد$qHint."
                        )
                        updateNotification(
                            processed = totalProcessed,
                            replied = totalAutoReplied,
                            isOnline = false,
                            queuedCount = queued
                        )
                        monitor.awaitOnline()
                        consecutiveFailures = 0
                        _serviceState.value = _serviceState.value.copy(
                            running = true,
                            isNetworkAvailable = true,
                            reconnectAttempt = 0,
                            nextRetryDelaySeconds = 0,
                            statusNoteFa = "اینترنت وصل شد؛ در حال ارسال صف پیام‌ها و ادامه دریافت از بله…"
                        )
                    }

                    // Flush any queued offline outbound messages through OutboundGuard before polling
                    val flushRes = runCatching {
                        container.flushOfflineOutboundQueue(settings)
                    }.getOrNull()
                    runCatching {
                        container.knowledgeServerSyncCoordinator.flushPendingQueue()
                    }
                    val queuedRemaining = container.offlineOutboundQueueStore.currentCount
                    if (flushRes != null && flushRes.sentCount > 0) {
                        totalAutoReplied += flushRes.sentCount
                        _serviceState.value = _serviceState.value.copy(
                            autoRepliedCount = totalAutoReplied,
                            queuedOutboundCount = queuedRemaining,
                            statusNoteFa = "${flushRes.sentCount} پیام صف‌آفلاین پس از اتصال مجدد ارسال شد."
                        )
                        updateNotification(totalProcessed, totalAutoReplied, isOnline = true, queuedCount = queuedRemaining)
                    }

                    val result = container.syncBaleUpdates(
                        autoRespondMatches = true,
                        settingsOverride = settings,
                        pollTimeoutSeconds = LONG_POLL_TIMEOUT_SECONDS
                    )
                    result.onSuccess { sync ->
                        consecutiveFailures = 0
                        val newlyProcessed = sync.processedMessages.size
                        val newlyReplied = sync.aiReplies + sync.ruleReplies
                        val newlyImported = sync.importedChannelDrafts
                        val aiErr = sync.lastAiError.orEmpty()
                        val currentQueued = container.offlineOutboundQueueStore.currentCount
                        // If updates arrived, poll immediately again without waiting
                        nextDelayMs = if (newlyProcessed > 0 || newlyImported > 0) 0L else POST_POLL_BREATHER_MS

                        if (newlyProcessed > 0 || newlyReplied > 0 || newlyImported > 0 || aiErr.isNotBlank()) {
                            totalProcessed += newlyProcessed
                            totalAutoReplied += newlyReplied
                            val importNote = if (newlyImported > 0) " • $newlyImported محصول جدید از کانال در صف تایید." else ""
                            val queueNote = if (currentQueued > 0) " • $currentQueued پیام در صف ارسال مجدد" else ""
                            val note = if (aiErr.isNotBlank()) {
                                "خطای پاسخ خودکار AI: $aiErr (پاسخ امن فعال است؛ در تلاش بعدی مجدداً بررسی می‌شود)"
                            } else {
                                "سرویس زنده فعال است • $totalProcessed پیام بررسی و $totalAutoReplied پاسخ ارسال شد.$importNote$queueNote"
                            }
                            _serviceState.value = _serviceState.value.copy(
                                running = true,
                                isNetworkAvailable = true,
                                processedCount = totalProcessed,
                                autoRepliedCount = totalAutoReplied,
                                queuedOutboundCount = currentQueued,
                                reconnectAttempt = 0,
                                nextRetryDelaySeconds = 0,
                                statusNoteFa = note,
                                lastErrorFa = aiErr
                            )
                            updateNotification(totalProcessed, totalAutoReplied, isOnline = true, queuedCount = currentQueued)
                        } else if (_serviceState.value.lastErrorFa.isNotBlank() || _serviceState.value.reconnectAttempt > 0) {
                            // Clear transient connection error once polling succeeds again
                            _serviceState.value = _serviceState.value.copy(
                                running = true,
                                isNetworkAvailable = true,
                                queuedOutboundCount = currentQueued,
                                reconnectAttempt = 0,
                                nextRetryDelaySeconds = 0,
                                statusNoteFa = getString(R.string.notif_bale_sync_text),
                                lastErrorFa = ""
                            )
                            updateNotification(totalProcessed, totalAutoReplied, isOnline = true, queuedCount = currentQueued)
                        }
                    }.onFailure { err ->
                        consecutiveFailures++
                        val onlineNow = monitor.refreshNow()
                        val backoffMs = NetworkConnectivityMonitor.computeReconnectBackoffMs(
                            consecutiveFailures = consecutiveFailures,
                            baseMs = ERROR_BACKOFF_BASE_MS
                        )
                        val retrySec = (backoffMs / 1000L).toInt().coerceAtLeast(1)
                        val safeErr = SecretMasker.safeMessage(err, "اختلال موقت در ارتباط با سرور بله")
                        if (BuildConfig.DEBUG) Log.w(TAG, "Background poll failed ($consecutiveFailures): $safeErr")
                        _serviceState.value = _serviceState.value.copy(
                            running = true,
                            isNetworkAvailable = onlineNow,
                            queuedOutboundCount = container.offlineOutboundQueueStore.currentCount,
                            reconnectAttempt = consecutiveFailures,
                            nextRetryDelaySeconds = retrySec,
                            lastErrorFa = safeErr,
                            statusNoteFa = if (!onlineNow) {
                                "اینترنت قطع است؛ سرویس زنده می‌ماند و به محض وصل شدن اینترنت دوباره متصل می‌شود."
                            } else {
                                "اختلال موقت در اتصال به بله: $safeErr (تلاش مجدد #$consecutiveFailures تا $retrySec ثانیه دیگر…)"
                            }
                        )
                        nextDelayMs = backoffMs
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    consecutiveFailures++
                    val backoffMs = NetworkConnectivityMonitor.computeReconnectBackoffMs(
                        consecutiveFailures = consecutiveFailures,
                        baseMs = ERROR_BACKOFF_BASE_MS
                    )
                    val retrySec = (backoffMs / 1000L).toInt().coerceAtLeast(1)
                    val safeErr = SecretMasker.safeMessage(e, "خطای غیرمنتظره در پایش پیام‌ها")
                    if (BuildConfig.DEBUG) Log.w(TAG, "Unexpected background poll error: $safeErr")
                    _serviceState.value = _serviceState.value.copy(
                        running = true,
                        reconnectAttempt = consecutiveFailures,
                        nextRetryDelaySeconds = retrySec,
                        lastErrorFa = safeErr,
                        statusNoteFa = "خطا در سرویس پایش: $safeErr (تلاش مجدد تا $retrySec ثانیه دیگر…)"
                    )
                    nextDelayMs = backoffMs
                }
                if (nextDelayMs > 0L) {
                    monitor.awaitReconnectDelayOrNetworkReturn(nextDelayMs)
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_bale_sync),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_bale_sync_desc)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(
        processed: Int,
        replied: Int,
        isOnline: Boolean = true,
        queuedCount: Int = 0
    ) {
        runCatching {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            manager.notify(
                NOTIFICATION_ID,
                buildLockScreenSafeNotification(processed, replied, isOnline, queuedCount)
            )
        }
    }

    /**
     * Builds a lock-screen safe notification (`VISIBILITY_SECRET`) containing strictly generic
     * status + numeric counters + Stop action — NEVER any customer name, phone, chatId, or text.
     */
    internal fun buildLockScreenSafeNotification(
        processed: Int,
        replied: Int,
        isOnline: Boolean = true,
        queuedCount: Int = 0
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BalePollingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val queueHint = if (queuedCount > 0) " • صف ارسال: $queuedCount" else ""
        val contentText = when {
            !isOnline -> "آفلاین • سرویس زنده است و پس از وصل اینترنت خودکار ادامه می‌دهد$queueHint"
            processed > 0 || replied > 0 ->
                "فعال در پس‌زمینه • $processed پیام بررسی و $replied پاسخ ارسال شد$queueHint"
            else -> "${getString(R.string.notif_bale_sync_text)}$queueHint"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_bale_sync_title))
            .setContentText(contentText)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.notif_action_stop), stopPending)
            .build()
    }

    companion object {
        const val ACTION_START = "com.example.service.BalePollingService.START"
        const val ACTION_STOP = "com.example.service.BalePollingService.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _serviceState = MutableStateFlow(PollingServiceState())
        val serviceState: StateFlow<PollingServiceState> = _serviceState.asStateFlow()

        fun start(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, BalePollingService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure { err ->
                if (BuildConfig.DEBUG) {
                    Log.e(TAG, "Unable to launch BalePollingService: ${SecretMasker.safeMessage(err)}")
                }
                handleStartBlockedFallback(appCtx, err)
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, BalePollingService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { appCtx.stopService(intent) }
            runCatching { BaleSyncWorker.cancelAll(appCtx) }
            _isRunning.value = false
            _serviceState.value = PollingServiceState(running = false)
        }

        private fun handleStartBlockedFallback(context: Context, err: Throwable) {
            val isQuotaOrBgBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                err is ForegroundServiceStartNotAllowedException
            val msg = if (isQuotaOrBgBlocked) {
                "محدودیت اجرای سرویس پس‌زمینه اندروید فعال شده است؛ پایش پیام‌ها به‌صورت دوره‌ای از طریق WorkManager ادامه می‌یابد."
            } else {
                "امکان اجرای سرویس زنده نبود؛ همگام‌سازی دوره‌ای WorkManager جایگزین شد."
            }
            _isRunning.value = false
            _serviceState.value = _serviceState.value.copy(
                running = false,
                timedOutByAndroid15 = isQuotaOrBgBlocked,
                workManagerFallbackActive = true,
                statusNoteFa = msg
            )
            runCatching { BaleSyncWorker.schedulePeriodicFallback(context) }
        }
    }
}
