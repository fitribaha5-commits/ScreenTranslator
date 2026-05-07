package com.screentranslator.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder

class TranslatorService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "translator_channel"
        private const val NOTIF_ID = 1
    }

    // MediaProjection
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    // WindowManager สำหรับ overlay
    private lateinit var windowManager: WindowManager

    // Views
    private var fabView: View? = null          // ปุ่มลอย
    private var overlayContainer: ViewGroup? = null  // container สำหรับคำแปล

    // Display info
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0

    // Coroutine
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // OCR
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    // HTTP
    private val httpClient = OkHttpClient()

    // State
    private var isTranslating = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        getScreenMetrics()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: return START_NOT_STICKY
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA)
        } ?: return START_NOT_STICKY

        val projManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = projManager.getMediaProjection(resultCode, data)

        setupImageReader()
        setupFloatingButton()

        return START_NOT_STICKY
    }

    // ─────────────────────────────────────────────
    // Screen capture setup
    // ─────────────────────────────────────────────

    private fun getScreenMetrics() {
        val metrics = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val bounds = wm.currentWindowMetrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
            screenDensity = resources.displayMetrics.densityDpi
        } else {
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getMetrics(metrics)
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
            screenDensity = metrics.densityDpi
        }
    }

    private fun setupImageReader() {
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ScreenTranslator",
            screenWidth, screenHeight, screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )
    }

    // ─────────────────────────────────────────────
    // Floating button overlay
    // ─────────────────────────────────────────────

    private fun setupFloatingButton() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 16
            y = 200
        }

        val fab = Button(this).apply {
            text = "แปล"
            textSize = 12f
            setPadding(24, 12, 24, 12)
            setBackgroundColor(0xFF1565C0.toInt())
            setTextColor(0xFFFFFFFF.toInt())

            // Drag support
            var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f
            setOnTouchListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x; initY = params.y
                        touchX = event.rawX; touchY = event.rawY
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initX + (event.rawX - touchX).toInt()
                        params.y = initY + (event.rawY - touchY).toInt()
                        windowManager.updateViewLayout(v, params)
                        true
                    }
                    else -> false
                }
            }

            setOnClickListener {
                if (!isTranslating) captureAndTranslate()
            }
        }

        fabView = fab
        windowManager.addView(fab, params)

        // Container สำหรับ overlay คำแปล
        setupOverlayContainer()
    }

    private fun setupOverlayContainer() {
        val params = WindowManager.LayoutParams(
            screenWidth, screenHeight,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        overlayContainer = object : FrameLayout(this) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                // แตะที่ overlay → ล้างคำแปล
                if (event.action == MotionEvent.ACTION_DOWN) {
                    clearTranslations()
                }
                return true
            }
        }
        windowManager.addView(overlayContainer, params)
    }

    // ─────────────────────────────────────────────
    // Capture → OCR → Translate → Overlay
    // ─────────────────────────────────────────────

    private fun captureAndTranslate() {
        isTranslating = true
        (fabView as? Button)?.text = "..."

        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { captureScreen() }
                if (bitmap == null) {
                    showToast("จับภาพไม่ได้")
                    return@launch
                }

                val blocks = withContext(Dispatchers.IO) { runOCR(bitmap) }
                if (blocks.isEmpty()) {
                    showToast("ไม่พบข้อความ")
                    return@launch
                }

                clearTranslations()

                // แปลและแสดงผลแต่ละ block
                for (block in blocks) {
                    val text = block.text.trim()
                    if (text.length < 2) continue

                    val translated = withContext(Dispatchers.IO) {
                        translateText(text)
                    }

                    if (translated != null && translated != text) {
                        showTranslationOverlay(block.boundingBox, translated)
                    }
                }

            } finally {
                isTranslating = false
                (fabView as? Button)?.text = "แปล"
            }
        }
    }

    private fun captureScreen(): Bitmap? {
        val image = imageReader?.acquireLatestImage() ?: return null
        return try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * screenWidth

            val bitmap = Bitmap.createBitmap(
                screenWidth + rowPadding / pixelStride,
                screenHeight,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)
            // crop to exact screen size
            Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
        } finally {
            image.close()
        }
    }

    private suspend fun runOCR(bitmap: Bitmap): List<Text.TextBlock> {
        return suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    cont.resume(result.textBlocks) {}
                }
                .addOnFailureListener {
                    cont.resume(emptyList()) {}
                }
        }
    }

    private fun translateText(text: String): String? {
        return try {
            // Google Translate unofficial endpoint (ฟรี ไม่ต้อง API key)
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single" +
                    "?client=gtx&sl=en&tl=th&dt=t&q=$encoded"

            val request = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()

            val response = httpClient.newCall(request).execute()
            val body = response.body?.string() ?: return null

            // Parse JSON array [[["แปล","original",...],...],...]
            val json = JSONArray(body)
            val translations = json.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until translations.length()) {
                val part = translations.getJSONArray(i)
                if (!part.isNull(0)) {
                    sb.append(part.getString(0))
                }
            }
            sb.toString().trim()
        } catch (e: Exception) {
            null
        }
    }

    // ─────────────────────────────────────────────
    // Overlay display
    // ─────────────────────────────────────────────

    private fun showTranslationOverlay(bounds: Rect?, translatedText: String) {
        if (bounds == null || overlayContainer == null) return

        val tv = TextView(this).apply {
            text = translatedText
            setTextColor(Color.WHITE)
            setBackgroundColor(0xDD1565C0.toInt()) // เข้มน้อยลงนิดนึง
            textSize = 13f
            setPadding(8, 4, 8, 4)
            maxWidth = bounds.width().coerceAtLeast(200)
        }

        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = bounds.left
            topMargin = bounds.top
        }

        overlayContainer?.addView(tv, lp)
    }

    private fun clearTranslations() {
        overlayContainer?.removeAllViews()
    }

    private fun showToast(msg: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    // ─────────────────────────────────────────────
    // Notification
    // ─────────────────────────────────────────────

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Screen Translator",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Screen Translator")
            .setContentText("กำลังทำงาน — กดปุ่ม 'แปล' บนหน้าจอ")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    // ─────────────────────────────────────────────
    // Cleanup
    // ─────────────────────────────────────────────

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        fabView?.let { windowManager.removeView(it) }
        overlayContainer?.let { windowManager.removeView(it) }
        virtualDisplay?.release()
        mediaProjection?.stop()
        imageReader?.close()
    }

    override fun onBind(intent: Intent?) = null
}
