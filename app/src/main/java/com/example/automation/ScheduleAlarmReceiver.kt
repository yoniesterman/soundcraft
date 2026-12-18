package com.example.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ruleId = intent.getStringExtra(RuleScheduler.EXTRA_RULE_ID) ?: return
        RuleExecutionWorker.enqueue(context, ruleId)
    }
}
