package com.realstrike.ar.network

import android.util.Log
import com.realstrike.ar.model.Player
import com.realstrike.ar.model.Team
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

object GameServer {
    const val PORT = 9877
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val clients = ConcurrentHashMap<String, PrintWriter>()
    val players = ConcurrentHashMap<String, Player>()

    var scoreT = 0
    var scoreCT = 0
    var bombPlanted = false

    var onPlayersUpdated: ((List<Player>) -> Unit)? = null

    fun start() {
        stop()
        acceptJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                serverSocket = ServerSocket(PORT)
                while (isActive) {
                    val socket = serverSocket!!.accept()
                    handleClient(socket)
                }
            } catch (e: Exception) {
                Log.e("GameServer", "Server stopped: ${e.message}")
            }
        }
    }

    private fun handleClient(socket: Socket) {
        CoroutineScope(Dispatchers.IO).launch {
            var playerId = ""
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = PrintWriter(socket.getOutputStream(), true)

                while (isActive) {
                    val line = reader.readLine() ?: break
                    val packet = GamePacket.fromJsonLine(line)
                    if (packet.type == PacketType.JOIN) {
                        playerId = packet.senderId
                        val name = packet.payload.optString("name", "Player")
                        val team = Team.valueOf(packet.payload.optString("team", "T"))
                        clients[playerId] = writer
                        players[playerId] = Player(playerId, name, team)
                        broadcastPlayerList()
                    } else {
                        processPacket(packet)
                    }
                }
            } catch (e: Exception) {
                Log.e("GameServer", "Client error: ${e.message}")
            } finally {
                if (playerId.isNotEmpty()) {
                    clients.remove(playerId)
                    players.remove(playerId)
                    broadcastPlayerList()
                }
                socket.close()
            }
        }
    }

    private fun processPacket(packet: GamePacket) {
        when (packet.type) {
            PacketType.START_MATCH -> broadcast(packet)
            PacketType.FLASHBANG -> broadcast(packet)
            PacketType.BOMB_PLANT -> {
                if (!bombPlanted) {
                    bombPlanted = true
                    broadcast(packet)
                }
            }
            PacketType.BOMB_DEFUSE -> {
                if (bombPlanted) {
                    bombPlanted = false
                    scoreCT++
                    broadcast(packet)
                    resetRound()
                }
            }
            PacketType.BOMB_EXPLODE -> {
                if (bombPlanted) {
                    bombPlanted = false
                    scoreT++
                    broadcast(packet)
                    resetRound()
                }
            }
            PacketType.HIT_CLAIM -> {
                val shooter = players[packet.senderId] ?: return
                if (!shooter.isAlive) return
                val baseDamage = packet.payload.optInt("damage", 25)
                val isHeadshot = packet.payload.optBoolean("headshot", false)
                val weaponName = packet.payload.optString("weapon", "Gun")

                val target = players.values.firstOrNull { it.team != shooter.team && it.isAlive } ?: return
                val finalDamage = if (target.armor > 0) (baseDamage * 0.75).toInt() else baseDamage
                target.armor = (target.armor - (baseDamage * 0.25).toInt()).coerceAtLeast(0)
                target.hp = (target.hp - finalDamage).coerceAtLeast(0)

                val dmgPayload = JSONObject().apply {
                    put("targetId", target.id)
                    put("hp", target.hp)
                    put("armor", target.armor)
                    put("damage", finalDamage)
                }
                broadcast(GamePacket(PacketType.DAMAGE, shooter.id, dmgPayload))

                if (target.hp <= 0) {
                    target.isAlive = false
                    target.deaths++
                    shooter.kills++
                    val killPayload = JSONObject().apply {
                        put("killerName", shooter.name)
                        put("victimName", target.name)
                        put("weapon", weaponName)
                        put("headshot", isHeadshot)
                    }
                    broadcast(GamePacket(PacketType.KILL, shooter.id, killPayload))

                    val aliveT = players.values.count { it.team == Team.T && it.isAlive }
                    val aliveCT = players.values.count { it.team == Team.CT && it.isAlive }
                    if (aliveT == 0 && !bombPlanted) {
                        scoreCT++
                        resetRound()
                    } else if (aliveCT == 0) {
                        scoreT++
                        resetRound()
                    }
                }
            }
        }
    }

    private fun resetRound() {
        bombPlanted = false
        players.values.forEach {
            it.hp = 100
            it.armor = 100
            it.isAlive = true
        }
        val payload = JSONObject().apply {
            put("scoreT", scoreT)
            put("scoreCT", scoreCT)
        }
        broadcast(GamePacket(PacketType.ROUND_RESET, "SERVER", payload))
    }

    private fun broadcastPlayerList() {
        val arr = JSONArray()
        players.values.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("team", p.team.name)
            })
        }
        val payload = JSONObject().put("players", arr)
        broadcast(GamePacket(PacketType.PLAYER_LIST, "SERVER", payload))
        CoroutineScope(Dispatchers.Main).launch {
            onPlayersUpdated?.invoke(players.values.toList())
        }
    }

    fun broadcast(packet: GamePacket) {
        val line = packet.toJsonLine()
        clients.values.forEach { writer ->
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    writer.println(line)
                } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        serverSocket?.close()
        clients.clear()
        players.clear()
    }
}
