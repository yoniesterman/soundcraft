package com.example.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.SoundPreferencesRepository
import com.example.shizuku.ShizukuAudioManager

class RuleExecutionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ruleId = inputData.getString(RuleScheduler.EXTRA_RULE_ID) ?: return Result.success()
        val repo = SoundPreferencesRepository.getInstance(applicationContext)
        val rule = repo.getRulesOnce().firstOrNull { it.id == ruleId } ?: return Result.success()
        if (!rule.enabled) return Result.success()

        val shizukuAudioManager = ShizukuAudioManager.getInstance(applicationContext)
        shizukuAudioManager.initialize()
        shizukuAudioManager.applyAutomationRule(rule)

        NotificationHelper.postRuleAppliedNotification(applicationContext, rule.name)
        RuleScheduler.scheduleTimeRule(applicationContext, rule)
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context, ruleId: String) {
            val data = Data.Builder()
                .putString(RuleScheduler.EXTRA_RULE_ID, ruleId)
                .build()
            val req = OneTimeWorkRequestBuilder<RuleExecutionWorker>()
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
