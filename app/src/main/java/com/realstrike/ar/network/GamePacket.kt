package com.realstrike.ar.network

import org.json.JSONObject

object PacketType {
    const val JOIN = "JOIN"
    const val PLAYER_LIST = "PLAYER_LIST"
    const val PLAYER_SIGNATURES = "PLAYER_SIGNATURES"
    const val START_MATCH = "START_MATCH"
    const val HIT_CLAIM = "HIT_CLAIM"
    const val DAMAGE = "DAMAGE"
    const val KILL = "KILL"
    const val ROUND_RESET = "ROUND_RESET"
}

data class GamePacket(
    val type: String,
    val senderId: String,
    val payload: JSONObject = JSONObject()
) {
    fun toJsonLine(): String {
        val root = JSONObject()
        root.put("type", type)
        root.put("senderId", senderId)
        root.put("payload", payload)
        return root.toString()
    }

    companion object {
        fun fromJsonLine(line: String): GamePacket {
            val root = JSONObject(line)
            return GamePacket(
                type = root.getString("type"),
                senderId = root.optString("senderId", ""),
                payload = root.optJSONObject("payload") ?: JSONObject()
            )
        }
    }
}
