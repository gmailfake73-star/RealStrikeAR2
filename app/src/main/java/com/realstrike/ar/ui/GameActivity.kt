package com.realstrike.ar.ui

import android.graphics.Color
import android.graphics.RectF
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.realstrike.ar.audio.SoundFX
import com.realstrike.ar.databinding.ActivityGameBinding
import com.realstrike.ar.model.Weapon
import com.realstrike.ar.network.GameClient
import com.realstrike.ar.network.GamePacket
import com.realstrike.ar.network.PacketType
import org.json.JSONObject
import java.util.concurrent.Executors

class GameActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGameBinding
    private lateinit var soundFX: SoundFX

    private var camera: Camera? = null
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val faceDetector by lazy {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .build()
        FaceDetection.getClient(opts)
    }

    private var currentWeaponIndex = 1
    private val weapons = Weapon.values()
    private val currentWeapon: Weapon
        get() = weapons[currentWeaponIndex]

    private var magAmmo = 30
    private var reserveAmmo = 90
    private var isReloading = false
    private var lastShotTime = 0L
    private var flashbangsLeft = 1

    private var hp = 100
    private var armor = 100
    private var isAlive = true
    private var bombTimer: CountDownTimer? = null
    private var isBombPlanted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        soundFX = SoundFX(this)
        equipWeapon(1)
        startCamera()
        setupControls()
        setupNetworkCallbacks()
        updateHudText()
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.previewView.surfaceProvider)
            }

            val analyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { imageProxy ->
                        analyzeFrame(imageProxy)
                    }
                }

            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analyzer
                )
            } catch (e: Exception) {
                Toast.makeText(this, "خطا در دوربین: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @OptIn(ExperimentalGetImage::class)
    private fun analyzeFrame(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        val imgW = imageProxy.width.toFloat()
        val imgH = imageProxy.height.toFloat()

        faceDetector.process(image)
            .addOnSuccessListener { faces ->
                val viewW = binding.hudOverlay.width.toFloat()
                val viewH = binding.hudOverlay.height.toFloat()
                if (viewW == 0f || viewH == 0f) return@addOnSuccessListener

                val scaleX = viewW / imgW
                val scaleY = viewH / imgH

                val detected = faces.map { face ->
                    val b = face.boundingBox
                    val head = RectF(
                        b.left * scaleX,
                        b.top * scaleY,
                        b.right * scaleX,
                        b.bottom * scaleY
                    )
                    val bodyWidth = head.width() * 1.9f
                    val bodyCenterX = head.centerX()
                    val body = RectF(
                        bodyCenterX - bodyWidth / 2f,
                        head.bottom,
                        bodyCenterX + bodyWidth / 2f,
                        (head.bottom + head.height() * 2.8f).coerceAtMost(viewH)
                    )
                    DetectedTarget(head, body)
                }
                binding.hudOverlay.targets = detected
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private fun setupControls() {
        binding.btnBombAction.text = if (GameClient.localTeam == "T") "PLANT C4" else "DEFUSE C4"

        binding.btnFire.setOnClickListener { fireWeapon() }
        binding.btnReload.setOnClickListener { reloadWeapon() }

        binding.btnSwitchWeapon.setOnClickListener {
            val next = (currentWeaponIndex + 1) % weapons.size
            equipWeapon(next)
        }

        binding.btnScope.setOnClickListener {
            val newScope = !binding.hudOverlay.isScoped
            binding.hudOverlay.isScoped = newScope
            camera?.cameraControl?.setZoomRatio(if (newScope) 2.5f else 1.0f)
        }

        binding.btnFlashbang.setOnClickListener {
            if (!isAlive || flashbangsLeft <= 0) return@setOnClickListener
            flashbangsLeft--
            binding.btnFlashbang.text = "FLASH ($flashbangsLeft)"
            GameClient.send(GamePacket(PacketType.FLASHBANG, GameClient.localPlayerId))
            Toast.makeText(this, "فلش‌بنگ پرتاب شد!", Toast.LENGTH_SHORT).show()
        }

        binding.btnBombAction.setOnClickListener {
            if (!isAlive) return@setOnClickListener
            if (GameClient.localTeam == "T" && !isBombPlanted) {
                GameClient.send(GamePacket(PacketType.BOMB_PLANT, GameClient.localPlayerId))
                if (GameClient.isSoloPractice) startBombCountdown()
            } else if (GameClient.localTeam == "CT" && isBombPlanted) {
                GameClient.send(GamePacket(PacketType.BOMB_DEFUSE, GameClient.localPlayerId))
                if (GameClient.isSoloPractice) stopBombCountdown("بمب خنثی شد!")
            }
        }
    }

    private fun equipWeapon(index: Int) {
        currentWeaponIndex = index
        magAmmo = currentWeapon.magSize
        reserveAmmo = currentWeapon.reserveAmmo
        isReloading = false
        binding.hudOverlay.isScoped = false
        camera?.cameraControl?.setZoomRatio(1.0f)
        binding.btnScope.visibility = if (currentWeapon.hasScope) View.VISIBLE else View.GONE
        updateHudText()
    }

    private fun fireWeapon() {
        if (!isAlive || isReloading) return
        val now = System.currentTimeMillis()
        if (now - lastShotTime < currentWeapon.fireRateMs) return
        if (magAmmo <= 0) {
            reloadWeapon()
            return
        }

        lastShotTime = now
        magAmmo--
        soundFX.playShot()

        val (hit, headshot) = binding.hudOverlay.checkCrosshairHit()
        if (hit) {
            soundFX.playHitmarker(headshot)
            binding.hudOverlay.triggerShootAnimation(headshot)
            val dmg = if (headshot) (currentWeapon.damage * currentWeapon.headshotMultiplier).toInt()
            else currentWeapon.damage

            val payload = JSONObject().apply {
                put("damage", dmg)
                put("headshot", headshot)
                put("weapon", currentWeapon.displayName)
            }
            GameClient.send(GamePacket(PacketType.HIT_CLAIM, GameClient.localPlayerId, payload))
            if (GameClient.isSoloPractice) {
                val msg = if (headshot) "HEADSHOT! (-$dmg)" else "HIT! (-$dmg)"
                binding.tvKillFeed.text = "${GameClient.localPlayerName} [${currentWeapon.displayName}] -> Target ($msg)"
            }
        } else {
            binding.hudOverlay.triggerShootAnimation(null)
        }
        updateHudText()
    }

    private fun reloadWeapon() {
        if (isReloading || reserveAmmo <= 0 || magAmmo == currentWeapon.magSize) return
        isReloading = true
        binding.tvWeaponAmmo.text = "${currentWeapon.displayName}  [RELOADING...]"
        binding.root.postDelayed({
            val needed = currentWeapon.magSize - magAmmo
            val loaded = minOf(needed, reserveAmmo)
            magAmmo += loaded
            reserveAmmo -= loaded
            isReloading = false
            updateHudText()
        }, currentWeapon.reloadTimeMs)
    }

    private fun setupNetworkCallbacks() {
        GameClient.onPacketReceived = { packet ->
            when (packet.type) {
                PacketType.DAMAGE -> {
                    if (packet.payload.optString("targetId") == GameClient.localPlayerId) {
                        hp = packet.payload.optInt("hp", hp)
                        armor = packet.payload.optInt("armor", armor)
                        soundFX.vibrate(150)
                        flashScreen(Color.argb(130, 255, 0, 0), 220)
                        if (hp <= 0) isAlive = false
                        updateHudText()
                    }
                }
                PacketType.KILL -> {
                    val killer = packet.payload.optString("killerName")
                    val victim = packet.payload.optString("victimName")
                    val weapon = packet.payload.optString("weapon")
                    val hs = if (packet.payload.optBoolean("headshot")) " [HEADSHOT]" else ""
                    binding.tvKillFeed.text = "$killer [$weapon$hs] ⌖ $victim"
                }
                PacketType.FLASHBANG -> {
                    if (packet.senderId != GameClient.localPlayerId) {
                        soundFX.playFlashbang()
                        flashScreen(Color.WHITE, 2600)
                    }
                }
                PacketType.BOMB_PLANT -> startBombCountdown()
                PacketType.BOMB_DEFUSE -> stopBombCountdown("بمب خنثی شد! CT برنده شد")
                PacketType.ROUND_RESET -> {
                    stopBombCountdown(null)
                    val sT = packet.payload.optInt("scoreT", 0)
                    val sCT = packet.payload.optInt("scoreCT", 0)
                    binding.tvScoreT.text = "T: $sT"
                    binding.tvScoreCT.text = "CT: $sCT"
                    hp = 100
                    armor = 100
                    isAlive = true
                    flashbangsLeft = 1
                    binding.btnFlashbang.text = "FLASH (1)"
                    equipWeapon(currentWeaponIndex)
                    Toast.makeText(this, "راند جدید شروع شد!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startBombCountdown() {
        isBombPlanted = true
        binding.tvBombBanner.visibility = View.VISIBLE
        bombTimer?.cancel()
        bombTimer = object : CountDownTimer(45_000L, 1_000L) {
            override fun onTick(ms: Long) {
                val sec = ms / 1000
                binding.tvBombBanner.text = "C4 PLANTED: ${sec}s"
                soundFX.playBombBeep()
            }

            override fun onFinish() {
                isBombPlanted = false
                binding.tvBombBanner.text = "BOOM!"
                GameClient.send(GamePacket(PacketType.BOMB_EXPLODE, GameClient.localPlayerId))
            }
        }.start()
    }

    private fun stopBombCountdown(message: String?) {
        bombTimer?.cancel()
        isBombPlanted = false
        binding.tvBombBanner.visibility = View.GONE
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun flashScreen(color: Int, durationMs: Long) {
        binding.screenEffectOverlay.setBackgroundColor(color)
        binding.screenEffectOverlay.visibility = View.VISIBLE
        binding.screenEffectOverlay.postDelayed({
            binding.screenEffectOverlay.visibility = View.GONE
        }, durationMs)
    }

    private fun updateHudText() {
        binding.tvHealthArmor.text = if (isAlive) "HP: $hp  |  ARMOR: $armor" else "ELIMINATED"
        binding.tvWeaponAmmo.text = "${currentWeapon.displayName}  [$magAmmo / $reserveAmmo]"
    }

    override fun onDestroy() {
        super.onDestroy()
        bombTimer?.cancel()
        soundFX.release()
        cameraExecutor.shutdown()
    }
}
