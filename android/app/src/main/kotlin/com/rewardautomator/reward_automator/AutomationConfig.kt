package com.rewardautomator.reward_automator

import android.content.Context

enum class AutomationMode(val wireName: String, val label: String, val shortLabel: String) {
    REWARD_AD("reward_ad", "Iklan Reward", "RWD"),
    DRAMA_WATCH("drama_watch", "Nonton Drama", "DRM"),
    TIKTOK_SEARCH("tiktok_search", "100 Pencarian", "SRC");

    companion object {
        fun fromWire(value: String?): AutomationMode =
            entries.firstOrNull { it.wireName == value } ?: REWARD_AD
    }
}

data class AutomationConfig(
    val mode: AutomationMode = AutomationMode.REWARD_AD,
    val tiktokPackages: List<String> = DEFAULT_TIKTOK_PACKAGES,
    val pineDramaPackages: List<String> = DEFAULT_PINE_PACKAGES,
    val tiktokAdSeconds: Int = 15,
    val tiktokAdBufferSeconds: Int = 4,
    val pineDramaAdSeconds: Int = 30,
    val pineDramaAdBufferSeconds: Int = 4,
    val midAdLockSeconds: Int = 5,
    val midAdBufferSeconds: Int = 2,
    val midAdMaxRetries: Int = 3,
    val searchTargetCount: Int = 100,
    val searchWaitSeconds: Int = 2,
    val searchBufferSeconds: Double = 0.0,
    val randomJitterMs: Int = 800,
    val useFallbackCloseCoords: Boolean = true,
    val closeButtonRelX: Double = 0.93,
    val closeButtonRelY: Double = 0.14,
    val pauseOnCaptcha: Boolean = true,
    val fallbackTopApp: String = "TIKTOK",
    val fallbackBottomApp: String = "PINE_DRAMA",
) {
    fun toMap(): Map<String, Any> = mapOf(
        "mode" to mode.wireName,
        "tiktokPackages" to tiktokPackages.joinToString(","),
        "pineDramaPackages" to pineDramaPackages.joinToString(","),
        "tiktokAdSeconds" to tiktokAdSeconds,
        "tiktokAdBufferSeconds" to tiktokAdBufferSeconds,
        "pineDramaAdSeconds" to pineDramaAdSeconds,
        "pineDramaAdBufferSeconds" to pineDramaAdBufferSeconds,
        "midAdLockSeconds" to midAdLockSeconds,
        "midAdBufferSeconds" to midAdBufferSeconds,
        "midAdMaxRetries" to midAdMaxRetries,
        "searchTargetCount" to searchTargetCount,
        "searchWaitSeconds" to searchWaitSeconds,
        "searchBufferSeconds" to searchBufferSeconds,
        "randomJitterMs" to randomJitterMs,
        "useFallbackCloseCoords" to useFallbackCloseCoords,
        "closeButtonRelX" to closeButtonRelX,
        "closeButtonRelY" to closeButtonRelY,
        "pauseOnCaptcha" to pauseOnCaptcha,
        "fallbackTopApp" to fallbackTopApp,
        "fallbackBottomApp" to fallbackBottomApp,
    )

    fun save(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("mode", mode.wireName)
            .putString("tiktokPackages", tiktokPackages.joinToString(","))
            .putString("pineDramaPackages", pineDramaPackages.joinToString(","))
            .putInt("tiktokAdSeconds", tiktokAdSeconds)
            .putInt("tiktokAdBufferSeconds", tiktokAdBufferSeconds)
            .putInt("pineDramaAdSeconds", pineDramaAdSeconds)
            .putInt("pineDramaAdBufferSeconds", pineDramaAdBufferSeconds)
            .putInt("midAdLockSeconds", midAdLockSeconds)
            .putInt("midAdBufferSeconds", midAdBufferSeconds)
            .putInt("midAdMaxRetries", midAdMaxRetries)
            .putInt("searchTargetCount", searchTargetCount)
            .putInt("searchWaitSeconds", searchWaitSeconds)
            .putFloat("searchBufferSeconds", searchBufferSeconds.toFloat())
            .putInt("randomJitterMs", randomJitterMs)
            .putBoolean("useFallbackCloseCoords", useFallbackCloseCoords)
            .putFloat("closeButtonRelX", closeButtonRelX.toFloat())
            .putFloat("closeButtonRelY", closeButtonRelY.toFloat())
            .putBoolean("pauseOnCaptcha", pauseOnCaptcha)
            .putString("fallbackTopApp", fallbackTopApp)
            .putString("fallbackBottomApp", fallbackBottomApp)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "reward_automator_prefs"

        val DEFAULT_TIKTOK_PACKAGES = listOf(
            "com.ss.android.ugc.trill",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.aweme",
            "com.zhiliaoapp.musically.go",
        )

        val DEFAULT_PINE_PACKAGES = listOf(
            "com.ss.android.ttmd.video",
        )

        fun parsePackages(raw: String?, fallback: List<String>): List<String> {
            if (raw.isNullOrBlank()) return fallback
            val parsed = raw.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            return if (parsed.isEmpty()) fallback else parsed
        }

        fun load(context: Context): AutomationConfig {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return AutomationConfig(
                mode = AutomationMode.fromWire(prefs.getString("mode", AutomationMode.REWARD_AD.wireName)),
                tiktokPackages = parsePackages(prefs.getString("tiktokPackages", null), DEFAULT_TIKTOK_PACKAGES),
                pineDramaPackages = parsePackages(prefs.getString("pineDramaPackages", null), DEFAULT_PINE_PACKAGES),
                tiktokAdSeconds = prefs.getInt("tiktokAdSeconds", 15).coerceIn(5, 120),
                tiktokAdBufferSeconds = prefs.getInt("tiktokAdBufferSeconds", 4).coerceIn(0, 30),
                pineDramaAdSeconds = prefs.getInt("pineDramaAdSeconds", 30).coerceIn(5, 120),
                pineDramaAdBufferSeconds = prefs.getInt("pineDramaAdBufferSeconds", 4).coerceIn(0, 30),
                midAdLockSeconds = prefs.getInt("midAdLockSeconds", 5).coerceIn(1, 30),
                midAdBufferSeconds = prefs.getInt("midAdBufferSeconds", 2).coerceIn(0, 20),
                midAdMaxRetries = prefs.getInt("midAdMaxRetries", 3).coerceIn(1, 10),
                searchTargetCount = prefs.getInt("searchTargetCount", 100).coerceIn(1, 500),
                searchWaitSeconds = prefs.getInt("searchWaitSeconds", 2).coerceIn(2, 20),
                searchBufferSeconds = prefs.getFloat("searchBufferSeconds", 0.0f).toDouble().coerceIn(0.0, 10.0),
                randomJitterMs = prefs.getInt("randomJitterMs", 800).coerceIn(0, 3000),
                useFallbackCloseCoords = prefs.getBoolean("useFallbackCloseCoords", true),
                closeButtonRelX = prefs.getFloat("closeButtonRelX", 0.93f).toDouble().coerceIn(0.5, 0.99),
                closeButtonRelY = prefs.getFloat("closeButtonRelY", 0.14f).toDouble().coerceIn(0.02, 0.4),
                pauseOnCaptcha = prefs.getBoolean("pauseOnCaptcha", true),
                fallbackTopApp = prefs.getString("fallbackTopApp", "TIKTOK") ?: "TIKTOK",
                fallbackBottomApp = prefs.getString("fallbackBottomApp", "PINE_DRAMA") ?: "PINE_DRAMA",
            )
        }

        fun fromMap(map: Map<String, Any?>, current: AutomationConfig): AutomationConfig {
            fun intVal(key: String, def: Int): Int = when (val v = map[key]) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull() ?: def
                else -> def
            }

            fun dblVal(key: String, def: Double): Double = when (val v = map[key]) {
                is Number -> v.toDouble()
                is String -> v.toDoubleOrNull() ?: def
                else -> def
            }

            fun boolVal(key: String, def: Boolean): Boolean = (map[key] as? Boolean) ?: def

            return current.copy(
                mode = AutomationMode.fromWire((map["mode"] as? String) ?: current.mode.wireName),
                tiktokPackages = parsePackages(map["tiktokPackages"] as? String, current.tiktokPackages),
                pineDramaPackages = parsePackages(map["pineDramaPackages"] as? String, current.pineDramaPackages),
                tiktokAdSeconds = intVal("tiktokAdSeconds", current.tiktokAdSeconds).coerceIn(5, 120),
                tiktokAdBufferSeconds = intVal("tiktokAdBufferSeconds", current.tiktokAdBufferSeconds).coerceIn(0, 30),
                pineDramaAdSeconds = intVal("pineDramaAdSeconds", current.pineDramaAdSeconds).coerceIn(5, 120),
                pineDramaAdBufferSeconds = intVal("pineDramaAdBufferSeconds", current.pineDramaAdBufferSeconds).coerceIn(0, 30),
                midAdLockSeconds = intVal("midAdLockSeconds", current.midAdLockSeconds).coerceIn(1, 30),
                midAdBufferSeconds = intVal("midAdBufferSeconds", current.midAdBufferSeconds).coerceIn(0, 20),
                midAdMaxRetries = intVal("midAdMaxRetries", current.midAdMaxRetries).coerceIn(1, 10),
                searchTargetCount = intVal("searchTargetCount", current.searchTargetCount).coerceIn(1, 500),
                searchWaitSeconds = intVal("searchWaitSeconds", current.searchWaitSeconds).coerceIn(2, 20),
                searchBufferSeconds = dblVal("searchBufferSeconds", current.searchBufferSeconds).coerceIn(0.0, 10.0),
                randomJitterMs = intVal("randomJitterMs", current.randomJitterMs).coerceIn(0, 3000),
                useFallbackCloseCoords = boolVal("useFallbackCloseCoords", current.useFallbackCloseCoords),
                closeButtonRelX = dblVal("closeButtonRelX", current.closeButtonRelX).coerceIn(0.5, 0.99),
                closeButtonRelY = dblVal("closeButtonRelY", current.closeButtonRelY).coerceIn(0.02, 0.4),
                pauseOnCaptcha = boolVal("pauseOnCaptcha", current.pauseOnCaptcha),
                fallbackTopApp = (map["fallbackTopApp"] as? String) ?: current.fallbackTopApp,
                fallbackBottomApp = (map["fallbackBottomApp"] as? String) ?: current.fallbackBottomApp,
            )
        }
    }
}
