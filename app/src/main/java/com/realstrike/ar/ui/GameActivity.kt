package com.realstrike.ar.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.realstrike.ar.audio.SoundFX
import com.realstrike.ar.databinding.ActivityGameBinding
import com.realstrike.ar.model.RgbColor
import com.realstrike.ar.model.ScanRegistry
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

    private val poseDetector by lazy {
        val opts = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
        PoseDetection.getClient(opts)
    }

    private val ownedWeapons = mutableSetOf(Weapon.GLOCK, Weapon.AK47)
    private var currentWeapon: Weapon = Weapon.AK47
    private var magAmmo = 30
    private var reserveAmmo = 90
    private var isReloading = false
    private var lastShotTime = 0L

    private var hp = 100
    private var armor = 100
    private var money = 1500
    private var medkits = 1
    private var isAlive = true

    private var selectedShopKey: String = Weapon.AK47.name
    private var lastShopTapKey: String = ""
    private var lastShopTapTime: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        soundFX = SoundFX(this)
        val prefs = getSharedPreferences("realstrike_prefs", Context.MODE_PRIVATE)
        binding.hudOverlay.crosshairStyle = prefs.getInt("crosshair_style", 0)

        equipWeapon(Weapon.AK47)
        startCamera()
        setupControls()
        setupNetworkCallbacks()
        refreshTopRightStrip()
        updateHudText()

        if (intent.getBooleanExtra("open_shop", false)) {
            openShop()
        }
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
                        analyzePose(imageProxy)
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
    private fun analyzePose(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val image = InputImage.fromMediaImage(mediaImage, rotation)
        val imgW = if (rotation == 90 || rotation == 270) imageProxy.height.toFloat() else imageProxy.width.toFloat()
        val imgH = if (rotation == 90 || rotation == 270) imageProxy.width.toFloat() else imageProxy.height.toFloat()

        poseDetector.process(image)
            .addOnSuccessListener { pose ->
                val viewW = binding.hudOverlay.width.toFloat()
                val viewH = binding.hudOverlay.height.toFloat()
                if (viewW == 0f || viewH == 0f) return@addOnSuccessListener

                val nose = pose.getPoseLandmark(PoseLandmark.NOSE)
                val lShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
                val rShoulder = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
                val lHip = pose.getPoseLandmark(PoseLandmark.LEFT_HIP)
                val rHip = pose.getPoseLandmark(PoseLandmark.RIGHT_HIP)

                if (lShoulder != null && rShoulder != null) {
                    val sx = viewW / imgW
                    val sy = viewH / imgH

                    val minX = minOf(lShoulder.position.x, rShoulder.position.x) * sx
                    val maxX = maxOf(lShoulder.position.x, rShoulder.position.x) * sx
                    val shoulderW = (maxX - minX).coerceAtLeast(60f)
                    val topY = minOf(lShoulder.position.y, rShoulder.position.y) * sy
                    val botY = if (lHip != null && rHip != null) {
                        maxOf(lHip.position.y, rHip.position.y) * sy
                    } else {
                        topY + shoulderW * 1.6f
                    }

                    val bodyBox = RectF(minX - 24f, topY - 12f, maxX + 24f, botY + 24f)
                    val headCenterX = nose?.let { it.position.x * sx } ?: bodyBox.centerX()
                    val headSize = (shoulderW * 0.48f).coerceAtLeast(44f)
                    val headBox = RectF(
                        headCenterX - headSize / 2f,
                        (topY - headSize - 8f).coerceAtLeast(0f),
                        headCenterX + headSize / 2f,
                        topY - 4f
                    )

                    val label = identifyFromPreview(bodyBox)
                    binding.hudOverlay.targets = listOf(DetectedTarget(headBox, bodyBox, label))
                } else {
                    binding.hudOverlay.targets = emptyList()
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private fun identifyFromPreview(bodyBox: RectF): String? {
        if (ScanRegistry.signatures.isEmpty()) return null
        val bmp: Bitmap = binding.previewView.bitmap ?: return null
        val x1 = bodyBox.left.toInt().coerceIn(0, bmp.width - 1)
        val x2 = bodyBox.right.toInt().coerceIn(x1 + 1, bmp.width)
        val y1 = bodyBox.top.toInt().coerceIn(0, bmp.height - 1)
        val y2 = bodyBox.bottom.toInt().coerceIn(y1 + 1, bmp.height)
        val midY = (y1 + y2) / 2

        val topRgb = sampleAvg(bmp, x1, y1, x2, midY)
        val botRgb = sampleAvg(bmp, x1, midY, x2, y2)
        return ScanRegistry.identifyPlayer(topRgb, botRgb)
    }

    private fun sampleAvg(bmp: Bitmap, x1: Int, y1: Int, x2: Int, y2: Int): RgbColor {
        var r = 0L; var g = 0L; var b = 0L; var c = 0
        for (y in y1 until y2 step 8) {
            for (x in x1 until x2 step 8) {
                val px = bmp.getPixel(x, y)
                r += Color.red(px); g += Color.green(px); b += Color.blue(px); c++
            }
        }
        if (c == 0) return RgbColor(128, 128, 128)
        return RgbColor((r / c).toInt(), (g / c).toInt(), (b / c).toInt())
    }

    private fun setupControls() {
        binding.btnMenu.setOnClickListener { finish() }
        binding.btnFire.setOnClickListener { fireWeapon() }
        binding.btnFireLeft.setOnClickListener { fireWeapon() }
        binding.btnReload.setOnClickListener { reloadWeapon() }
        binding.btnCenterAim.setOnClickListener { binding.hudOverlay.resetAimToCenter() }

        binding.btnScope.setOnClickListener {
            val newScope = !binding.hudOverlay.isScoped
            binding.hudOverlay.isScoped = newScope
            camera?.cameraControl?.setZoomRatio(if (newScope) 2.5f else 1.0f)
        }

        binding.btnOpenCart.setOnClickListener { openShop() }
        binding.btnCloseShop.setOnClickListener { binding.armoryOverlay.visibility = View.GONE }
        binding.btnBuySelected.setOnClickListener { purchaseOrEquipShopItem(selectedShopKey) }

        binding.btnUseMedkit.setOnClickListener {
            if (!isAlive) return@setOnClickListener
            if (medkits <= 0) {
                Toast.makeText(this, "بسته جان نداری! از سبد خرید بخر.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (hp >= 100) return@setOnClickListener
            medkits--
            hp = (hp + 50).coerceAtMost(100)
            updateHudText()
            refreshTopRightStrip()
        }
    }

    private fun openShop() {
        binding.tvShopMoney.text = "پول شما: $ $money"
        binding.shopGrid.removeAllViews()

        // 9 Weapons
        for (w in Weapon.values()) {
            val owned = ownedWeapons.contains(w)
            val status = if (currentWeapon == w) "در دست" else if (owned) "خریده‌شده" else "$ ${w.price}"
            addShopCard(w.name, w.displayName, status, w.iconDrawableName, selectedShopKey == w.name)
        }
        // Health Kit
        addShopCard("MEDKIT", "بسته جان (+50 HP)", "$ 300", "icon_medkit", selectedShopKey == "MEDKIT")
        // Armor Vest
        addShopCard("VEST", "جلیقه ضد گلوله", "$ 650", "icon_vest", selectedShopKey == "VEST")

        binding.armoryOverlay.visibility = View.VISIBLE
    }

    private fun addShopCard(key: String, title: String, priceText: String, iconRes: String, isSelected: Boolean) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
            setBackgroundColor(if (isSelected) Color.parseColor("#33FF9800") else Color.parseColor("#222B38"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(8, 8, 8, 8)
            }
        }
        val params = android.widget.GridLayout.LayoutParams().apply {
            width = 0
            columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
            setMargins(8, 8, 8, 8)
        }
        card.layoutParams = params

        val resId = resources.getIdentifier(iconRes, "drawable", packageName)
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(120, 64)
            scaleType = ImageView.ScaleType.FIT_CENTER
            if (resId != 0) setImageResource(resId)
        }
        val tvTitle = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
        }
        val tvPrice = TextView(this).apply {
            text = priceText
            setTextColor(Color.parseColor("#4CAF50"))
            textSize = 11f
            gravity = Gravity.CENTER
        }

        card.addView(iv)
        card.addView(tvTitle)
        card.addView(tvPrice)

        card.setOnClickListener {
            val now = System.currentTimeMillis()
            if (lastShopTapKey == key && now - lastShopTapTime < 450L) {
                purchaseOrEquipShopItem(key)
            } else {
                selectedShopKey = key
                lastShopTapKey = key
                lastShopTapTime = now
                openShop()
            }
        }
        binding.shopGrid.addView(card)
    }

    private fun purchaseOrEquipShopItem(key: String) {
        if (key == "MEDKIT") {
            if (money >= 300) {
                money -= 300
                medkits++
                Toast.makeText(this, "بسته جان خریداری شد!", Toast.LENGTH_SHORT).show()
                binding.armoryOverlay.visibility = View.GONE
            } else Toast.makeText(this, "پول کافی نیست!", Toast.LENGTH_SHORT).show()
        } else if (key == "VEST") {
            if (money >= 650) {
                money -= 650
                armor = 100
                Toast.makeText(this, "جلیقه ضد گلوله تجهیز شد!", Toast.LENGTH_SHORT).show()
                binding.armoryOverlay.visibility = View.GONE
            } else Toast.makeText(this, "پول کافی نیست!", Toast.LENGTH_SHORT).show()
        } else {
            val w = Weapon.values().firstOrNull { it.name == key } ?: return
            if (ownedWeapons.contains(w)) {
                equipWeapon(w)
                binding.armoryOverlay.visibility = View.GONE
            } else if (money >= w.price) {
                money -= w.price
                ownedWeapons.add(w)
                equipWeapon(w)
                Toast.makeText(this, "${w.displayName} خریداری شد!", Toast.LENGTH_SHORT).show()
                binding.armoryOverlay.visibility = View.GONE
            } else {
                Toast.makeText(this, "پول کافی نیست!", Toast.LENGTH_SHORT).show()
            }
        }
        refreshTopRightStrip()
        updateHudText()
    }

    private fun refreshTopRightStrip() {
        binding.topRightItemsStrip.removeAllViews()
        for (w in ownedWeapons) {
            val resId = resources.getIdentifier(w.iconDrawableName, "drawable", packageName)
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(68, 32).apply { setMargins(4, 0, 4, 0) }
                scaleType = ImageView.ScaleType.FIT_CENTER
                alpha = if (w == currentWeapon) 1.0f else 0.55f
                if (resId != 0) setImageResource(resId)
                setOnClickListener { equipWeapon(w) }
            }
            binding.topRightItemsStrip.addView(iv)
        }
        if (medkits > 0) {
            val resId = resources.getIdentifier("icon_medkit", "drawable", packageName)
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(36, 32).apply { setMargins(4, 0, 4, 0) }
                scaleType = ImageView.ScaleType.FIT_CENTER
                if (resId != 0) setImageResource(resId)
                setOnClickListener { binding.btnUseMedkit.performClick() }
            }
            binding.topRightItemsStrip.addView(iv)
        }
    }

    private fun equipWeapon(w: Weapon) {
        currentWeapon = w
        magAmmo = w.magSize
        reserveAmmo = w.reserveAmmo
        isReloading = false
        binding.hudOverlay.isScoped = false
        camera?.cameraControl?.setZoomRatio(1.0f)
        binding.btnScope.visibility = if (w.hasScope) View.VISIBLE else View.GONE

        val fpResId = resources.getIdentifier(w.fpDrawableName, "drawable", packageName)
        if (fpResId != 0) {
            binding.hudOverlay.weaponBitmap = BitmapFactory.decodeResource(resources, fpResId)
        }
        refreshTopRightStrip()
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

        val (hit, headshot, recognizedLabel) = binding.hudOverlay.checkCrosshairHit()
        if (hit) {
            soundFX.playHitmarker(headshot)
            binding.hudOverlay.triggerShootAnimation(headshot)
            val dmg = if (headshot) (currentWeapon.damage * currentWeapon.headshotMultiplier).toInt()
            else currentWeapon.damage

            val payload = JSONObject().apply {
                put("damage", dmg)
                put("headshot", headshot)
                put("weapon", currentWeapon.displayName)
                put("targetName", recognizedLabel ?: "")
            }
            GameClient.send(GamePacket(PacketType.HIT_CLAIM, GameClient.localPlayerId, payload))
            if (GameClient.isSoloPractice) {
                money += if (headshot) 200 else 100
                val targetName = recognizedLabel ?: "هدف"
                val msg = if (headshot) "HEADSHOT! (-$dmg)" else "HIT! (-$dmg)"
                binding.tvKillFeed.text = "${GameClient.localPlayerName} [${currentWeapon.displayName}] -> $targetName ($msg)"
            }
        } else {
            binding.hudOverlay.triggerShootAnimation(null)
        }
        updateHudText()
    }

    private fun reloadWeapon() {
        if (isReloading || reserveAmmo <= 0 || magAmmo == currentWeapon.magSize) return
        isReloading = true
        binding.hudOverlay.startReloadAnimation(currentWeapon.reloadTimeMs)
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
                    val killerId = packet.payload.optString("killerId")
                    if (killerId == GameClient.localPlayerId) money += 400
                    val killer = packet.payload.optString("killerName")
                    val victim = packet.payload.optString("victimName")
                    val weapon = packet.payload.optString("weapon")
                    val hs = if (packet.payload.optBoolean("headshot")) " [HEADSHOT]" else ""
                    binding.tvKillFeed.text = "$killer [$weapon$hs] ⌖ $victim"
                    updateHudText()
                }
                PacketType.ROUND_RESET -> {
                    val sT = packet.payload.optInt("scoreT", 0)
                    val sCT = packet.payload.optInt("scoreCT", 0)
                    binding.tvScoreT.text = "T: $sT"
                    binding.tvScoreCT.text = "CT: $sCT"
                    hp = 100
                    armor = 100
                    isAlive = true
                    equipWeapon(currentWeapon)
                    Toast.makeText(this, "راند جدید شروع شد!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun flashScreen(color: Int, durationMs: Long) {
        binding.screenEffectOverlay.setBackgroundColor(color)
        binding.screenEffectOverlay.visibility = View.VISIBLE
        binding.screenEffectOverlay.postDelayed({
            binding.screenEffectOverlay.visibility = View.GONE
        }, durationMs)
    }

    private fun updateHudText() {
        binding.tvHealthArmor.text = if (isAlive) "🛡 $armor   ❤ $hp" else "ELIMINATED"
        binding.tvMoney.text = "$ $money"
        binding.btnUseMedkit.text = "+ جان ($medkits)"
        binding.tvWeaponAmmo.text = "${currentWeapon.displayName}  [$magAmmo / $reserveAmmo]"
    }

    override fun onDestroy() {
        super.onDestroy()
        soundFX.release()
        cameraExecutor.shutdown()
    }
}
