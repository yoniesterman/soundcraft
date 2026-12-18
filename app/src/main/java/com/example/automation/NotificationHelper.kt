package com.example.automation

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {
    private const val CHANNEL_REBOOT = "soundcraft_reboot_shizuku"
    private const val CHANNEL_SCHEDULE = "soundcraft_volume_schedule"
    private const val NOTIF_REBOOT_ID = 4101
    private const val NOTIF_SCHEDULE_ID = 4102

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val rebootChannel = NotificationChannel(
            CHANNEL_REBOOT,
            context.getString(R.string.notif_channel_reboot_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_reboot_desc)
        }
        val scheduleChannel = NotificationChannel(
            CHANNEL_SCHEDULE,
            context.getString(R.string.notif_channel_schedule_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_schedule_desc)
        }
        nm.createNotificationChannel(rebootChannel)
        nm.createNotificationChannel(scheduleChannel)
    }

    fun postRebootShizukuReminder(context: Context) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_REBOOT)
            .setSmallIcon(R.drawable.ic_qs_mixer)
            .setContentTitle("Reconnect Shizuku for SoundCraft")
            .setContentText("Your device restarted. Tap to re-enable per-app volume and output routing.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_REBOOT_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun postRuleAppliedNotification(context: Context, ruleName: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context,
            2,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_SCHEDULE)
            .setSmallIcon(R.drawable.ic_qs_mixer)
            .setContentTitle("Applied volume rule: $ruleName")
            .setContentText("Master and per-app levels updated automatically.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_SCHEDULE_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}
