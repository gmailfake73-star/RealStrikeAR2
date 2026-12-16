package com.realstrike.ar.model

enum class Weapon(
    val displayName: String,
    val price: Int,
    val damage: Int,
    val headshotMultiplier: Double,
    val magSize: Int,
    val reserveAmmo: Int,
    val fireRateMs: Long,
    val reloadTimeMs: Long,
    val hasScope: Boolean,
    val fpDrawableName: String,
    val iconDrawableName: String
) {
    GLOCK("Glock-18", 0, 24, 2.2, 20, 80, 200L, 1300L, false, "fp_glock", "icon_glock"),
    DEAGLE("Desert Eagle", 700, 54, 2.6, 7, 35, 420L, 1600L, false, "fp_deagle", "icon_deagle"),
    MP7("MP7", 1500, 26, 2.1, 30, 120, 85L, 1700L, false, "fp_mp7", "icon_mp7"),
    P90("P90", 2350, 24, 2.0, 50, 150, 75L, 2100L, false, "fp_p90", "icon_p90"),
    NOVA("Nova Shotgun", 1050, 74, 1.8, 8, 24, 700L, 2000L, false, "fp_nova", "icon_nova"),
    AK47("AK-47", 2700, 38, 2.8, 30, 90, 110L, 2000L, false, "fp_ak47", "icon_ak47"),
    M4A4("M4A4", 3100, 34, 2.6, 30, 90, 95L, 1900L, false, "fp_m4a4", "icon_m4a4"),
    AWP("AWP Sniper", 4750, 115, 3.0, 5, 15, 1000L, 2600L, true, "fp_awp", "icon_awp"),
    M249("M249 Heavy", 5200, 33, 2.2, 100, 200, 85L, 3100L, false, "fp_m249", "icon_m249")
}
