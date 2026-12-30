package dev.jbrio.lightmaps.backend

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import app.organicmaps.sdk.downloader.MapManager

/**
 * Keeps queued offline-map downloads alive while the Maps UI is in the
 * background or the screen is off. The native storage downloader does the
 * transfer; this service only holds a data-sync foreground slot until the
 * download queue drains.
 */
class MapsDownloadService : Service(), MapManager.StorageCallback {
    private val handler = Handler(Looper.getMainLooper())
    private var subscriptionSlot = 0
    private var enqueuing = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val renewWakeLock = Runnable { acquireWakeLock() }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Map downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Offline map download progress"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
        subscriptionSlot = MapManager.nativeSubscribe(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != ACTION_DOWNLOAD && action != ACTION_RETRY && action != ACTION_UPDATE) {
            stopIfIdle(startId)
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (error: Throwable) {
            Log.w(TAG, "Could not enter foreground: ${error.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        enqueuing = true
        try {
            val ids = intent.getStringArrayExtra(EXTRA_COUNTRY_IDS) ?: emptyArray()
            when (action) {
                ACTION_DOWNLOAD -> if (ids.isNotEmpty()) {
                    MapManager.startDownload(ids, intent.getBooleanExtra(EXTRA_WITH_TERRAIN, true))
                }
                ACTION_RETRY -> ids.firstOrNull()?.let { MapManager.retryDownload(it) }
                ACTION_UPDATE -> ids.firstOrNull()?.let { MapManager.startUpdate(it) }
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Could not start map download: ${error.message}")
        } finally {
            enqueuing = false
        }
        stopIfIdle(startId)
        return START_NOT_STICKY
    }

    override fun onStatusChanged(data: MutableList<MapManager.StorageCallbackData>) {
        if (!enqueuing) stopIfIdle(-1)
    }

    override fun onProgress(countryId: String, progress: MapManager.Progress) = Unit

    private fun stopIfIdle(startId: Int) {
        if (MapManager.isDownloading()) return
        finishForeground()
        if (startId >= 0) stopSelf(startId) else stopSelf()
    }

    private fun finishForeground() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        releaseWakeLock()
    }

    private fun buildNotification(): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_maps_notification)
            .setContentTitle("Light Organic Maps")
            .setContentText("Downloading offline maps")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            val pending = PendingIntent.getActivity(
                this,
                1,
                launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.setContentIntent(pending)
        }
        return builder.build()
    }

    private fun acquireWakeLock() {
        try {
            val power = getSystemService(PowerManager::class.java)
            val lock = wakeLock ?: power.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "LightOrganicMaps:downloads",
            ).apply {
                setReferenceCounted(false)
            }.also { wakeLock = it }
            if (lock.isHeld) lock.release()
            lock.acquire(WAKELOCK_TIMEOUT_MS)
            handler.removeCallbacks(renewWakeLock)
            handler.postDelayed(renewWakeLock, WAKELOCK_RENEW_MS)
        } catch (error: Throwable) {
            Log.w(TAG, "Could not hold download wake lock: ${error.message}")
        }
    }

    private fun releaseWakeLock() {
        handler.removeCallbacks(renewWakeLock)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        finishForeground()
        if (subscriptionSlot > 0) MapManager.nativeUnsubscribe(subscriptionSlot)
        subscriptionSlot = 0
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "LightMapsDownload"
        private const val CHANNEL_ID = "light_maps_downloads"
        private const val NOTIFICATION_ID = 1202
        private const val ACTION_DOWNLOAD = "dev.jbrio.lightmaps.action.DOWNLOAD_MAPS"
        private const val ACTION_RETRY = "dev.jbrio.lightmaps.action.RETRY_MAP"
        private const val ACTION_UPDATE = "dev.jbrio.lightmaps.action.UPDATE_MAP"
        private const val EXTRA_COUNTRY_IDS = "country_ids"
        private const val EXTRA_WITH_TERRAIN = "with_terrain"
        private const val WAKELOCK_TIMEOUT_MS = 10 * 60 * 1000L
        private const val WAKELOCK_RENEW_MS = 5 * 60 * 1000L

        fun startDownload(context: Context, countryId: String) =
            startDownload(context, arrayOf(countryId), true)

        fun startDownload(context: Context, countryIds: Array<String>, withTerrain: Boolean) {
            val intent = Intent(context, MapsDownloadService::class.java).apply {
                action = ACTION_DOWNLOAD
                putExtra(EXTRA_COUNTRY_IDS, countryIds)
                putExtra(EXTRA_WITH_TERRAIN, withTerrain)
            }
            context.startForegroundService(intent)
        }

        fun startRetry(context: Context, countryId: String) {
            val intent = Intent(context, MapsDownloadService::class.java).apply {
                action = ACTION_RETRY
                putExtra(EXTRA_COUNTRY_IDS, arrayOf(countryId))
            }
            context.startForegroundService(intent)
        }

        fun startUpdate(context: Context, countryId: String) {
            val intent = Intent(context, MapsDownloadService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_COUNTRY_IDS, arrayOf(countryId))
            }
            context.startForegroundService(intent)
        }
    }
}
