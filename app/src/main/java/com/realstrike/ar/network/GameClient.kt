package com.realstrike.ar.network

import android.util.Log
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Socket
import java.util.UUID

object GameClient {
    val localPlayerId: String = UUID.randomUUID().toString().take(8)
    var localPlayerName: String = "Player"
    var localTeam: String = "T"
    var isSoloPractice: Boolean = false

    private var socket: Socket? = null
    private var writer: PrintWriter? = null
    private var readJob: Job? = null

    var onPacketReceived: ((GamePacket) -> Unit)? = null
    var onConnectionResult: ((Boolean, String) -> Unit)? = null

    fun connect(hostIp: String, port: Int = GameServer.PORT, name: String, team: String) {
        localPlayerName = name
        localTeam = team
        isSoloPractice = false
        disconnect()

        readJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                socket = Socket(hostIp, port)
                writer = PrintWriter(socket!!.getOutputStream(), true)
                val reader = BufferedReader(InputStreamReader(socket!!.getInputStream()))

                val joinPayload = JSONObject().apply {
                    put("name", name)
                    put("team", team)
                }
                send(GamePacket(PacketType.JOIN, localPlayerId, joinPayload))

                withContext(Dispatchers.Main) {
                    onConnectionResult?.invoke(true, "متصل شد به $hostIp")
                }

                while (isActive) {
                    val line = reader.readLine() ?: break
                    val packet = GamePacket.fromJsonLine(line)
                    withContext(Dispatchers.Main) {
                        onPacketReceived?.invoke(packet)
                    }
                }
            } catch (e: Exception) {
                Log.e("GameClient", "Connection error: ${e.message}")
                withContext(Dispatchers.Main) {
                    onConnectionResult?.invoke(false, "خطا در اتصال: ${e.message}")
                }
            }
        }
    }

    fun send(packet: GamePacket) {
        if (isSoloPractice) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                writer?.println(packet.toJsonLine())
            } catch (e: Exception) {
                Log.e("GameClient", "Send error: ${e.message}")
            }
        }
    }

    fun disconnect() {
        readJob?.cancel()
        socket?.close()
        socket = null
        writer = null
    }
}
