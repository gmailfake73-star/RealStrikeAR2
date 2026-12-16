package com.realstrike.ar.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.realstrike.ar.databinding.ActivityLobbyBinding
import com.realstrike.ar.model.Team
import com.realstrike.ar.network.*

class LobbyActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLobbyBinding
    private var isHost = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLobbyBinding.inflate(layoutInflater)
        setContentView(binding.root)

        loadPlayerProfile()
        requestCameraPermission()
        setupListeners()
        startLanDiscoveryListener()
    }

    private fun loadPlayerProfile() {
        val prefs = getSharedPreferences("realstrike_prefs", Context.MODE_PRIVATE)
        val savedName = prefs.getString("player_name", "") ?: ""
        if (savedName.isEmpty()) {
            binding.settingsOverlay.visibility = View.VISIBLE
        } else {
            binding.etPlayerName.setText(savedName)
            binding.tvProfileName.text = "Player: $savedName"
        }
    }

    private fun savePlayerName(name: String) {
        val finalName = name.ifBlank { "Player" }
        getSharedPreferences("realstrike_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("player_name", finalName)
            .apply()
        binding.etPlayerName.setText(finalName)
        binding.tvProfileName.text = "Player: $finalName"
    }

    private fun requestCameraPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 100)
        }
    }

    private fun startLanDiscoveryListener() {
        LanDiscovery.startListening { ip, name, _ ->
            if (!isHost && binding.etHostIp.text.isNullOrEmpty()) {
                binding.etHostIp.setText(ip)
            }
            binding.tvDiscoveryStatus.text = "سرور پیدا شد: $name ($ip)"
        }
    }

    private fun selectedTeam(): Team {
        return if (binding.rbTerrorist.isChecked) Team.T else Team.CT
    }

    private fun setupListeners() {
        binding.btnOpenSettings.setOnClickListener {
            binding.settingsOverlay.visibility = View.VISIBLE
        }

        binding.btnSaveSettings.setOnClickListener {
            savePlayerName(binding.etPlayerName.text.toString().trim())
            binding.settingsOverlay.visibility = View.GONE
        }

        binding.btnOpenMultiplayer.setOnClickListener {
            binding.multiplayerOverlay.visibility = View.VISIBLE
        }

        binding.btnCloseMultiplayer.setOnClickListener {
            binding.multiplayerOverlay.visibility = View.GONE
        }

        binding.btnOpenArmoryPreview.setOnClickListener {
            Toast.makeText(this, "زرادخانه ۱۶ سلاح در مرحله ۳ اضافه می‌شود!", Toast.LENGTH_SHORT).show()
        }

        GameClient.onConnectionResult = { ok, msg ->
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            if (ok && isHost) binding.btnStartMatch.isEnabled = true
        }

        GameClient.onPacketReceived = { packet ->
            when (packet.type) {
                PacketType.PLAYER_LIST -> {
                    val arr = packet.payload.optJSONArray("players")
                    val sb = StringBuilder()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            sb.append("• ${obj.getString("name")} [${obj.getString("team")}]\n")
                        }
                    }
                    binding.tvPlayersList.text = sb.toString().ifEmpty { "در انتظار بازیکن..." }
                }
                PacketType.START_MATCH -> launchGame()
            }
        }

        binding.btnHostGame.setOnClickListener {
            val name = binding.etPlayerName.text.toString().ifBlank { "Host" }
            isHost = true
            GameServer.start()
            LanDiscovery.startBroadcasting(name, GameServer.PORT)
            GameClient.connect("127.0.0.1", GameServer.PORT, name, selectedTeam().name)
            binding.tvDiscoveryStatus.text = "سرور ساخته شد! دوستانت روی همین هات‌اسپات Join بزنند."
            binding.btnStartMatch.isEnabled = true
        }

        binding.btnJoinGame.setOnClickListener {
            val ip = binding.etHostIp.text.toString().trim()
            if (ip.isEmpty()) {
                Toast.makeText(this, "لطفاً IP میزبان را وارد کنید", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            isHost = false
            val name = binding.etPlayerName.text.toString().ifBlank { "Player" }
            GameClient.connect(ip, GameServer.PORT, name, selectedTeam().name)
        }

        binding.btnStartMatch.setOnClickListener {
            if (isHost) {
                GameServer.broadcast(GamePacket(PacketType.START_MATCH, GameClient.localPlayerId))
            }
        }

        binding.btnSoloPractice.setOnClickListener {
            GameClient.isSoloPractice = true
            GameClient.localPlayerName = binding.etPlayerName.text.toString().ifBlank { "Solo" }
            GameClient.localTeam = selectedTeam().name
            launchGame()
        }
    }

    private fun launchGame() {
        startActivity(Intent(this, GameActivity::class.java))
    }

    override fun onDestroy() {
        super.onDestroy()
        LanDiscovery.stopListening()
        if (isHost) LanDiscovery.stopBroadcasting()
    }
}
