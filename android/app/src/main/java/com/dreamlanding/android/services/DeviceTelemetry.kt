package com.dreamlanding.android.services

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.dreamlanding.android.data.ConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.*

data class ResolvedPlace(
    val placeName: String,
    val isHome: Boolean,
    val latApprox: Double?,
    val lonApprox: Double?,
    val distanceFromHomeMeters: Int? = null
)

object DeviceTelemetry {
    fun getBatteryPercent(context: Context): Int? {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        return ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
    }

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    private fun roundApprox(value: Double): Double = round(value * 100.0) / 100.0

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    @SuppressLint("MissingPermission")
    suspend fun getFreshLocation(context: Context, timeoutMs: Long = 6000L): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        // Try API 30+ active single fix first (GPS -> NETWORK fallback)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val providers = listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            ).filter { p ->
                try { lm.allProviders.contains(p) && lm.isProviderEnabled(p) } catch (_: Exception) { false }
            }
            for (provider in providers) {
                val got = withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        try {
                            lm.getCurrentLocation(
                                provider,
                                signal,
                                context.mainExecutor
                            ) { loc ->
                                if (cont.isActive) cont.resume(loc)
                            }
                        } catch (_: Exception) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (got != null) return got
            }
        }

        // Fallback: newest lastKnownLocation across all enabled providers
        return try {
            val candidates = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { p ->
                try { lm.getLastKnownLocation(p) } catch (_: Exception) { null }
            }
            candidates.maxByOrNull { it.time }
        } catch (_: SecurityException) {
            null
        }
    }

    /**
     * Privacy-first: computes home/work/away distance locally on the phone.
     * In manual HOME/WORK modes, skips GPS completely (saves battery & prevents drift)
     * and reports calibrated fence semantics + coarse coordinates.
     */
    suspend fun resolveCurrentPlace(context: Context, config: ConfigStore): ResolvedPlace {
        when (config.manualPlaceMode) {
            com.dreamlanding.android.data.ManualPlaceMode.HOME -> {
                return ResolvedPlace(
                    placeName = config.defaultPlaceName.ifBlank { "家" },
                    isHome = true,
                    latApprox = config.homeLat?.let { roundApprox(it) },
                    lonApprox = config.homeLon?.let { roundApprox(it) },
                    distanceFromHomeMeters = 0
                )
            }
            com.dreamlanding.android.data.ManualPlaceMode.WORK -> {
                return ResolvedPlace(
                    placeName = config.workPlaceName.ifBlank { "单位" },
                    isHome = false,
                    latApprox = config.workLat?.let { roundApprox(it) },
                    lonApprox = config.workLon?.let { roundApprox(it) }
                )
            }
            com.dreamlanding.android.data.ManualPlaceMode.AUTO -> Unit
        }

        val loc = getFreshLocation(context)
        if (loc == null) {
            return ResolvedPlace(
                placeName = config.defaultPlaceName,
                isHome = config.defaultPlaceName == "家",
                latApprox = null,
                lonApprox = null
            )
        }

        val latApprox = roundApprox(loc.latitude)
        val lonApprox = roundApprox(loc.longitude)
        val homeLat = config.homeLat
        val homeLon = config.homeLon
        val workLat = config.workLat
        val workLon = config.workLon

        var homeDist: Int? = null
        if (homeLat != null && homeLon != null) {
            val dist = distanceMeters(loc.latitude, loc.longitude, homeLat, homeLon).toInt()
            homeDist = dist
            if (dist <= config.homeRadiusMeters.toInt()) {
                return ResolvedPlace(
                    placeName = config.defaultPlaceName.ifBlank { "家" },
                    isHome = true,
                    latApprox = latApprox,
                    lonApprox = lonApprox,
                    distanceFromHomeMeters = dist
                )
            }
        }

        if (workLat != null && workLon != null) {
            val workDist = distanceMeters(loc.latitude, loc.longitude, workLat, workLon).toInt()
            if (workDist <= config.workRadiusMeters.toInt()) {
                return ResolvedPlace(
                    placeName = config.workPlaceName.ifBlank { "单位" },
                    isHome = false,
                    latApprox = latApprox,
                    lonApprox = lonApprox,
                    distanceFromHomeMeters = homeDist
                )
            }
        }

        if (homeLat != null && homeLon != null) {
            val label = reverseGeocodeShort(context, loc.latitude, loc.longitude) ?: "外出"
            return ResolvedPlace(
                placeName = label,
                isHome = false,
                latApprox = latApprox,
                lonApprox = lonApprox,
                distanceFromHomeMeters = homeDist
            )
        }

        // If home coordinate isn't calibrated yet, fall back to configured label
        return ResolvedPlace(
            placeName = config.defaultPlaceName,
            isHome = config.defaultPlaceName == "家",
            latApprox = latApprox,
            lonApprox = lonApprox
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocodeShort(context: Context, lat: Double, lon: Double): String? =
        withContext(Dispatchers.IO) {
            try {
                if (!Geocoder.isPresent()) return@withContext null
                val geocoder = Geocoder(context, Locale.CHINA)
                val list = geocoder.getFromLocation(lat, lon, 1) ?: return@withContext null
                val addr = list.firstOrNull() ?: return@withContext null
                val sub = addr.subLocality?.trim().orEmpty()
                val thoroughfare = addr.thoroughfare?.trim().orEmpty()
                val feature = addr.featureName?.trim().orEmpty()
                val combined = when {
                    sub.isNotBlank() && thoroughfare.isNotBlank() -> "$sub·$thoroughfare"
                    thoroughfare.isNotBlank() -> thoroughfare
                    feature.isNotBlank() && !feature.all { it.isDigit() } -> feature
                    sub.isNotBlank() -> sub
                    else -> addr.locality?.trim().orEmpty()
                }
                combined.takeIf { it.isNotBlank() }?.take(18)
            } catch (_: Exception) {
                null
            }
        }
}
