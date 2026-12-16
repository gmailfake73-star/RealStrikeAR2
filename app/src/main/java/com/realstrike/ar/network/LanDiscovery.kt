package com.realstrike.ar.network

import android.util.Log
import kotlinx.coroutines.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object LanDiscovery {
    private const val DISCOVERY_PORT = 9876
    private const val PREFIX = "REALSTRIKE_HOST:"
    private var broadcastJob: Job? = null
    private var listenJob: Job? = null

    fun startBroadcasting(hostName: String, tcpPort: Int = 9877) {
        stopBroadcasting()
        broadcastJob = CoroutineScope(Dispatchers.IO).launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                val message = "$PREFIX$hostName:$tcpPort".toByteArray()
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                while (isActive) {
                    val packet = DatagramPacket(message, message.size, broadcastAddr, DISCOVERY_PORT)
                    socket.send(packet)
                    delay(1500)
                }
            } catch (e: Exception) {
                Log.e("LanDiscovery", "Broadcast error: ${e.message}")
            } finally {
                socket?.close()
            }
        }
    }

    fun stopBroadcasting() {
        broadcastJob?.cancel()
        broadcastJob = null
    }

    fun startListening(onServerFound: (hostIp: String, hostName: String, port: Int) -> Unit) {
        stopListening()
        listenJob = CoroutineScope(Dispatchers.IO).launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(DISCOVERY_PORT).apply {
                    broadcast = true
                    soTimeout = 3000
                }
                val buffer = ByteArray(512)
                while (isActive) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val msg = String(packet.data, 0, packet.length)
                        if (msg.startsWith(PREFIX)) {
                            val parts = msg.removePrefix(PREFIX).split(":")
                            if (parts.size >= 2) {
                                val name = parts[0]
                                val port = parts[1].toIntOrNull() ?: 9877
                                val ip = packet.address.hostAddress ?: continue
                                withContext(Dispatchers.Main) {
                                    onServerFound(ip, name, port)
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (e: Exception) {
                Log.e("LanDiscovery", "Listen error: ${e.message}")
            } finally {
                socket?.close()
            }
        }
    }

    fun stopListening() {
        listenJob?.cancel()
        listenJob = null
    }
}
