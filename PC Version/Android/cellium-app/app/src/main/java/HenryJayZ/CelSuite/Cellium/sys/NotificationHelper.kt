package HenryJayZ.CelSuite.Cellium.sys

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import HenryJayZ.CelSuite.Cellium.R
import HenryJayZ.CelSuite.Cellium.ui.LiveCallActivity
import HenryJayZ.CelSuite.Cellium.ui.MainActivity

/** Companion + reply notifications. Zero emoji in code - clean status text. */
object NotificationHelper {
    const val CH_COMPANION = "cellium_companion"
    const val CH_MESSAGES = "cellium_messages"
    const val ID_COMPANION = 1001
    const val ID_REPLY = 1002

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(
            CH_COMPANION, "Companion", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(
            CH_MESSAGES, "Replies", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun tap(ctx: Context, cls: Class<*>, extra: Pair<String, String>? = null): PendingIntent {
        val i = Intent(ctx, cls).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (extra != null) i.putExtra(extra.first, extra.second)
        return PendingIntent.getActivity(ctx, cls.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun showCompanion(ctx: Context, wakeOn: Boolean) {
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(ctx, CH_COMPANION)
            .setSmallIcon(android.R.drawable.presence_online)
            .setContentTitle(if (wakeOn) "Cel is listening" else "Cel is resting")
            .setContentText(if (wakeOn) "Say Okay Cel anywhere" else "Tap to open Cellium")
            .setContentIntent(tap(ctx, MainActivity::class.java))
            .addAction(0, "Live call", tap(ctx, LiveCallActivity::class.java))
            .setOngoing(true)
            .setSilent(true)
            .build()
        nm.notify(ID_COMPANION, n)
    }

    fun showReply(ctx: Context, preview: String) {
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(ctx, CH_MESSAGES)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle("Cel replied")
            .setContentText(preview.take(120))
            .setContentIntent(tap(ctx, MainActivity::class.java))
            .setAutoCancel(true)
            .build()
        nm.notify(ID_REPLY, n)
    }

    fun hideAll(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ID_COMPANION)
        nm.cancel(ID_REPLY)
    }
}
