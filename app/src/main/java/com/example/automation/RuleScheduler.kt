package com.example.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.data.RuleTriggerType
import com.example.data.SoundPreferencesRepository
import com.example.data.VolumeAutomationRule
import java.util.Calendar

object RuleScheduler {

    const val EXTRA_RULE_ID = "extra_rule_id"

    suspend fun rescheduleAll(context: Context) {
        val repo = SoundPreferencesRepository.getInstance(context)
        val rules = repo.getRulesOnce()
        for (rule in rules) {
            if (rule.triggerType == RuleTriggerType.TIME) {
                if (rule.enabled) {
                    scheduleTimeRule(context, rule)
                } else {
                    cancelRule(context, rule.id)
                }
            }
        }
    }

    fun scheduleTimeRule(context: Context, rule: VolumeAutomationRule) {
        if (!rule.enabled || rule.triggerType != RuleTriggerType.TIME || rule.daysOfWeek.isEmpty()) {
            cancelRule(context, rule.id)
            return
        }
        val nextTriggerMillis = computeNextTriggerTimeMillis(rule) ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildPendingIntent(context, rule.id)
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            nextTriggerMillis,
            pendingIntent
        )
    }

    fun cancelRule(context: Context, ruleId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildPendingIntent(context, ruleId))
    }

    fun computeNextTriggerTimeMillis(rule: VolumeAutomationRule, nowMillis: Long = System.currentTimeMillis()): Long? {
        if (rule.daysOfWeek.isEmpty()) return null
        val candidate = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, rule.hour.coerceIn(0, 23))
            set(Calendar.MINUTE, rule.minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        for (offsetDays in 0..7) {
            val check = (candidate.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, offsetDays)
            }
            val dow = check.get(Calendar.DAY_OF_WEEK)
            if (rule.daysOfWeek.contains(dow) && check.timeInMillis > nowMillis + 1_000L) {
                return check.timeInMillis
            }
        }
        return null
    }

    private fun buildPendingIntent(context: Context, ruleId: String): PendingIntent {
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            putExtra(EXTRA_RULE_ID, ruleId)
        }
        return PendingIntent.getBroadcast(
            context,
            ruleId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
