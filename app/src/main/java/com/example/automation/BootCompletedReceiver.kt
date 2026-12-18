package com.example.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.SoundPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                RuleScheduler.rescheduleAll(context)
                val settings = SoundPreferencesRepository.getInstance(context).getSettingsOnce()
                if (settings.rebootReminderEnabled) {
                    val shizukuRunning = try {
                        Shizuku.pingBinder()
                    } catch (_: Throwable) {
                        false
                    }
                    if (!shizukuRunning) {
                        NotificationHelper.postRebootShizukuReminder(context)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
