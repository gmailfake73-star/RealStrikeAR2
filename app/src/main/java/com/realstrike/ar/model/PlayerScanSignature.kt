package com.realstrike.ar.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

data class RgbColor(val r: Int, val g: Int, val b: Int) {
    fun distanceTo(other: RgbColor): Double {
        val dr = (r - other.r).toDouble()
        val dg = (g - other.g).toDouble()
        val db = (b - other.b).toDouble()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("r", r); put("g", g); put("b", b)
    }

    companion object {
        fun fromJson(obj: JSONObject?): RgbColor? {
            if (obj == null) return null
            return RgbColor(obj.optInt("r"), obj.optInt("g"), obj.optInt("b"))
        }
    }
}

data class PlayerScanSignature(
    val playerName: String,
    val team: String,
    var frontTop: RgbColor? = null,
    var frontBot: RgbColor? = null,
    var backTop: RgbColor? = null,
    var backBot: RgbColor? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("playerName", playerName)
        put("team", team)
        frontTop?.let { put("frontTop", it.toJson()) }
        frontBot?.let { put("frontBot", it.toJson()) }
        backTop?.let { put("backTop", it.toJson()) }
        backBot?.let { put("backBot", it.toJson()) }
    }

    companion object {
        fun fromJson(obj: JSONObject): PlayerScanSignature {
            return PlayerScanSignature(
                playerName = obj.getString("playerName"),
                team = obj.optString("team", "T"),
                frontTop = RgbColor.fromJson(obj.optJSONObject("frontTop")),
                frontBot = RgbColor.fromJson(obj.optJSONObject("frontBot")),
                backTop = RgbColor.fromJson(obj.optJSONObject("backTop")),
                backBot = RgbColor.fromJson(obj.optJSONObject("backBot"))
            )
        }
    }
}

object ScanRegistry {
    val signatures = mutableListOf<PlayerScanSignature>()

    fun toJsonArray(): JSONArray {
        val arr = JSONArray()
        signatures.forEach { arr.put(it.toJson()) }
        return arr
    }

    fun loadFromJsonArray(arr: JSONArray?) {
        signatures.clear()
        if (arr == null) return
        for (i in 0 until arr.length()) {
            signatures.add(PlayerScanSignature.fromJson(arr.getJSONObject(i)))
        }
    }

    fun identifyPlayer(topColor: RgbColor, botColor: RgbColor): String? {
        if (signatures.isEmpty()) return null
        var bestLabel: String? = null
        var bestScore = 99999.0

        for (sig in signatures) {
            if (sig.frontTop != null && sig.frontBot != null) {
                val d = sig.frontTop!!.distanceTo(topColor) + sig.frontBot!!.distanceTo(botColor)
                if (d < bestScore) {
                    bestScore = d
                    bestLabel = "${sig.playerName} (جلو)"
                }
            }
            if (sig.backTop != null && sig.backBot != null) {
                val d = sig.backTop!!.distanceTo(topColor) + sig.backBot!!.distanceTo(botColor)
                if (d < bestScore) {
                    bestScore = d
                    bestLabel = "${sig.playerName} (عقب)"
                }
            }
        }
        return if (bestScore < 165.0) bestLabel else null
    }
}
