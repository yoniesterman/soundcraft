package com.example.automation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.example.data.RuleTriggerType
import com.example.data.VolumeAutomationRule

data class LocationMatchResult(
    val currentLat: Double?,
    val currentLon: Double?,
    val distancesByRuleId: Map<String, Float>,
    val matchedRules: List<VolumeAutomationRule>
)

object LocationRuleEvaluator {

    fun hasCoarseLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun evaluateLocationRules(
        context: Context,
        rules: List<VolumeAutomationRule>
    ): LocationMatchResult {
        if (!hasCoarseLocationPermission(context)) {
            return LocationMatchResult(null, null, emptyMap(), emptyList())
        }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(
            LocationManager.FUSED_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var bestLocation: Location? = null
        for (provider in providers) {
            try {
                if (lm.isProviderEnabled(provider)) {
                    val loc = lm.getLastKnownLocation(provider)
                    if (loc != null && (bestLocation == null || loc.time > bestLocation.time)) {
                        bestLocation = loc
                    }
                }
            } catch (_: Throwable) {
            }
        }

        if (bestLocation == null) {
            return LocationMatchResult(null, null, emptyMap(), emptyList())
        }

        val distances = HashMap<String, Float>()
        val matched = ArrayList<VolumeAutomationRule>()
        val resultBuffer = FloatArray(1)

        for (rule in rules) {
            if (rule.triggerType != RuleTriggerType.LOCATION) continue
            Location.distanceBetween(
                bestLocation.latitude,
                bestLocation.longitude,
                rule.latitude,
                rule.longitude,
                resultBuffer
            )
            val dist = resultBuffer[0]
            distances[rule.id] = dist
            if (rule.enabled && dist <= rule.radiusMeters.toFloat()) {
                matched.add(rule)
            }
        }

        return LocationMatchResult(
            currentLat = bestLocation.latitude,
            currentLon = bestLocation.longitude,
            distancesByRuleId = distances,
            matchedRules = matched
        )
    }
}
