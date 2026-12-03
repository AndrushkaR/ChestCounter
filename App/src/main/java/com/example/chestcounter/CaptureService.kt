package com.example.chestcounter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var curW = 0
    private var curH = 0
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private var overlay: Overlay? = null
    private var detector: ChestDetector? = null
    private var lastTs = 0L
    private val prefs by lazy { getSharedPreferences("c", MODE_PRIVATE) }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) { handler.post { configure() } }
    }

    override fun onBind(i: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) return START_NOT_STICKY
        val code = intent?.getIntExtra("code", 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        startAsForeground()

        if (!OpenCVLoader.initLocal()) { stopSelf(); return START_NOT_STICKY }
        detector = ChestDetector(this)

        thread = HandlerThread("capture").also { it.start() }
        handler = Handler(thread.looper)

        overlay = Overlay(this, prefs.getInt("count", 0)) { prefs.edit().putInt("count", it).apply() }
        overlay!!.show()

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(code, data).also {
            it.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, handler)
        }
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .registerDisplayListener(displayListener, handler)
        handler.post { configure() }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("cc", "Счётчик сундуков", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, "cc")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Счётчик сундуков работает")
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }
    }

    /** Создаёт/пересоздаёт захват под текущую ориентацию (кадр шириной 960 px). */
    @Suppress("DEPRECATION")
    private fun configure() {
        val proj = projection ?: return
        val dm = DisplayMetrics()
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val w = 960
        val h = (dm.heightPixels * 960L / dm.widthPixels).toInt()
        if (w == curW && h == curH && reader != null) return
        curW = w; curH = h

        val old = reader
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ onImage(it) }, handler)
        reader = r
        if (vd == null) {
            vd = proj.createVirtualDisplay(
                "cc", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler
            )
        } else {
            vd!!.resize(w, h, dm.densityDpi)
            vd!!.surface = r.surface
        }
        old?.close()
    }

    private fun onImage(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (e: Exception) { null } ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastTs < 250) return
            lastTs = now

            val p = img.planes[0]
            val rowPx = p.rowStride / p.pixelStride
            val bmp = Bitmap.createBitmap(rowPx, img.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(p.buffer)
            val rgba = Mat()
            Utils.bitmapToMat(bmp, rgba)
            bmp.recycle()
            val gray = Mat()
            Imgproc.cvtColor(rgba.submat(0, img.height, 0, img.width), gray, Imgproc.COLOR_RGBA2GRAY)
            rgba.release()

            val res = detector!!.process(gray, now)
            gray.release()

            if (res.counted) overlay?.increment()
            overlay?.debug("open %.2f  closed %.2f %s".format(res.open, res.closed, if (res.isOpen) "●" else ""))
        } catch (e: Exception) {
            // пропускаем кадр
        } finally {
            img.close()
        }
    }

    override fun onDestroy() {
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(displayListener)
        overlay?.hide()
        vd?.release()
        reader?.close()
        projection?.stop()
        if (::thread.isInitialized) thread.quitSafely()
        super.onDestroy()
    }
}
