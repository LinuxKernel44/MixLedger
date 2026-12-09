package io.github.linuxkernel44.mixledger.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.linuxkernel44.mixledger.BuildConfig
import io.github.linuxkernel44.mixledger.MainActivity
import io.github.linuxkernel44.mixledger.MixLedgerApp
import io.github.linuxkernel44.mixledger.R
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.net.ServerUrlResult
import io.github.linuxkernel44.mixledger.data.net.normalizeServerUrl
import io.github.linuxkernel44.mixledger.data.studio.NotificationDto
import io.github.linuxkernel44.mixledger.data.studio.NotificationsDto
import java.util.concurrent.TimeUnit

/** Decides which server notifications are news. Pure, so it is tested without Android. */
object NotificationPlanner {
    /** One notification can grow ("3 comments") without changing its id, so the count is part of its identity. */
    fun key(n: NotificationDto) = "${n.id}:${n.count}"

    /** Unread ones this device has not told the user about. With no history yet (first run) nothing is news: no flood. */
    fun news(items: List<NotificationDto>, seen: Set<String>?): List<NotificationDto> =
        if (seen == null) emptyList() else items.filter { it.unread && key(it) !in seen }.sortedBy { it.id }

    /** Remember everything that was on the server's list now (capped, newest last). */
    fun remember(items: List<NotificationDto>, seen: Set<String>?): Set<String> =
        ((seen ?: emptySet()) + items.map(::key)).toList().takeLast(300).toSet()
}

object StudioAlerts {
    const val CHANNEL = "studio_activity"
    private const val WORK = "studio-alerts"
    private const val PREFS = "alerts"
    private const val SEEN = "seen"

    /** Starts, retimes or stops the background check. Safe to call at any time. */
    fun schedule(context: Context, enabled: Boolean, everyMinutes: Int) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) { wm.cancelUniqueWork(WORK); return }
        val request = PeriodicWorkRequestBuilder<StudioPollWorker>(everyMinutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun canPost(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    internal fun seen(context: Context): Set<String>? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(SEEN, null)

    internal fun saveSeen(context: Context, seen: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(SEEN, seen).apply()
    }

    /** Signing out forgets what was announced, so the next account starts clean. */
    fun forget(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Studio activity", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Client comments, decisions, deliveries and file changes"
            })
        }
    }

    @SuppressLint("MissingPermission") // checked by canPost()
    internal fun post(context: Context, news: List<NotificationDto>) {
        if (news.isEmpty() || !canPost(context)) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val nm = NotificationManagerCompat.from(context)
        fun build(title: String, text: String) = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_player).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
        if (news.size <= 3) {
            news.forEach { nm.notify(it.id.toInt(), build(it.title, it.body).build()) }
        } else {
            nm.notify(SUMMARY_ID, build("${news.size} new updates", news.take(4).joinToString("\n") { it.title }).build())
        }
    }

    private const val SUMMARY_ID = 1

    internal suspend fun check(context: Context): Boolean {
        val container = (context.applicationContext as MixLedgerApp).container
        val saved = container.sessions.load()
        if (saved.demo || !saved.isSignedIn) return true
        val server = (normalizeServerUrl(saved.serverUrl!!, BuildConfig.DEBUG) as? ServerUrlResult.Ok)?.url ?: return true
        val list: NotificationsDto = try {
            container.backgroundApi(server, csrf = { saved.csrf }).get("api/notifications?limit=30", NotificationsDto.serializer())
        } catch (e: ApiException) {
            return true // offline or signed out: try again next time
        }
        val seen = seen(context)
        post(context, NotificationPlanner.news(list.items, seen))
        saveSeen(context, NotificationPlanner.remember(list.items, seen))
        return true
    }
}

/** The background check. Runs about as often as the user chose and does nothing when signed out or in demo mode. */
class StudioPollWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        StudioAlerts.check(applicationContext)
        return Result.success()
    }
}
