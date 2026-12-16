package com.realstrike.ar.model

enum class Weapon(
    val displayName: String,
    val damage: Int,
    val headshotMultiplier: Double,
    val magSize: Int,
    val reserveAmmo: Int,
    val fireRateMs: Long,
    val reloadTimeMs: Long,
    val hasScope: Boolean = false
) {
    GLOCK("Glock-18", 24, 2.2, 20, 80, 220L, 1400L),
    AK47("AK-47", 36, 2.8, 30, 90, 110L, 2100L),
    M4A4("M4A4", 31, 2.5, 30, 90, 95L, 2000L),
    AWP("AWP Sniper", 105, 3.0, 5, 15, 1100L, 2800L, hasScope = true),
    NOVA("Nova Shotgun", 68, 1.8, 8, 24, 750L, 2200L)
}
