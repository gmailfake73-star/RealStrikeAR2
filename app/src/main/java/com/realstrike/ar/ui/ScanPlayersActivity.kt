package com.realstrike.ar.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.realstrike.ar.databinding.ActivityScanPlayersBinding
import com.realstrike.ar.model.PlayerScanSignature
import com.realstrike.ar.model.RgbColor
import com.realstrike.ar.model.ScanRegistry
import com.realstrike.ar.network.GameClient
import com.realstrike.ar.network.GameServer

class ScanPlayersActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScanPlayersBinding
    private val playerEntries = mutableListOf<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScanPlayersBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupPlayerSpinner()
        startCamera()
        setupButtons()
        updateSummaryText()
    }

    private fun setupPlayerSpinner() {
        val serverPlayers = GameServer.players.values.toList()
        if (serverPlayers.isNotEmpty()) {
            serverPlayers.forEach { playerEntries.add(it.name to it.team.name) }
        } else {
            playerEntries.add(GameClient.localPlayerName to GameClient.localTeam)
            playerEntries.add("Player 2" to "CT")
        }

        val labels = playerEntries.map { "${it.first} [${it.second}]" }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        binding.spinnerPlayers.adapter = adapter
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.scanPreviewView.surfaceProvider)
            }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setupButtons() {
        binding.btnCaptureFront.setOnClickListener { captureSide(isFront = true) }
        binding.btnCaptureBack.setOnClickListener { captureSide(isFront = false) }
        binding.btnScanDone.setOnClickListener {
            GameServer.broadcastSignatures()
            finish()
        }
    }

    private fun captureSide(isFront: Boolean) {
        val idx = binding.spinnerPlayers.selectedItemPosition
        if (idx < 0 || idx >= playerEntries.size) return
        val (name, team) = playerEntries[idx]

        val bmp: Bitmap? = binding.scanPreviewView.bitmap
        val (topRgb, botRgb) = extractTopBottomColors(bmp)

        var sig = ScanRegistry.signatures.firstOrNull { it.playerName == name }
        if (sig == null) {
            sig = PlayerScanSignature(name, team)
            ScanRegistry.signatures.add(sig)
        }
        if (isFront) {
            sig.frontTop = topRgb
            sig.frontBot = botRgb
        } else {
            sig.backTop = topRgb
            sig.backBot = botRgb
        }

        val sideLabel = if (isFront) "جلو" else "عقب"
        Toast.makeText(this, "عکس تمام‌بدن $sideLabel برای $name ثبت شد!", Toast.LENGTH_SHORT).show()
        updateSummaryText()
    }

    private fun extractTopBottomColors(bmp: Bitmap?): Pair<RgbColor, RgbColor> {
        if (bmp == null) return RgbColor(100, 120, 140) to RgbColor(60, 70, 90)
        val w = bmp.width
        val h = bmp.height
        val topColor = averageRegion(bmp, w / 3, h / 4, (w * 2) / 3, h / 2)
        val botColor = averageRegion(bmp, w / 3, h / 2, (w * 2) / 3, (h * 3) / 4)
        return topColor to botColor
    }

    private fun averageRegion(bmp: Bitmap, x1: Int, y1: Int, x2: Int, y2: Int): RgbColor {
        var r = 0L; var g = 0L; var b = 0L; var count = 0
        val step = 6
        for (y in y1 until y2 step step) {
            for (x in x1 until x2 step step) {
                val px = bmp.getPixel(x, y)
                r += Color.red(px)
                g += Color.green(px)
                b += Color.blue(px)
                count++
            }
        }
        if (count == 0) return RgbColor(128, 128, 128)
        return RgbColor((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
    }

    private fun updateSummaryText() {
        if (ScanRegistry.signatures.isEmpty()) {
            binding.tvScannedSummary.text = "وضعیت اسکن: هنوز عکسی ثبت نشده"
            return
        }
        val sb = StringBuilder("ثبت‌شده‌ها: ")
        ScanRegistry.signatures.forEach { s ->
            val f = if (s.frontTop != null) "جلو✅" else "جلو❌"
            val b = if (s.backTop != null) "عقب✅" else "عقب❌"
            sb.append("${s.playerName} ($f $b)  |  ")
        }
        binding.tvScannedSummary.text = sb.toString()
    }
}
