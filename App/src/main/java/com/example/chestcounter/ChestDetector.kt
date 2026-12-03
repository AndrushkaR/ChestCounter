package com.example.chestcounter

import android.content.Context
import android.graphics.BitmapFactory
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Ищет на кадре (серый, ширина 960) шаблоны закрытого и открытого сундука.
 * Считает +1, когда после «закрытого» появляется «открытый».
 */
class ChestDetector(private val ctx: Context) {

    data class Result(val open: Double, val closed: Double, val counted: Boolean, val isOpen: Boolean)

    private val prefs = ctx.getSharedPreferences("c", Context.MODE_PRIVATE)
    private val openT = load("open_chest.png")
    private val closedT = load("closed_chest.png")
    private val scales = doubleArrayOf(0.5, 0.7, 1.0, 1.4, 2.0)

    private var openFrames = 0
    private var missFrames = 0
    private var isOpen = false
    private var armedUntil = 0L
    private var lastCountAt = 0L

    // Скриншоты-шаблоны сняты в ширину 3168 px, кадр захвата — 960 px.
    private fun load(name: String): Mat {
        val bmp = ctx.assets.open(name).use { BitmapFactory.decodeStream(it) }
        val m = Mat()
        Utils.bitmapToMat(bmp, m)
        Imgproc.cvtColor(m, m, Imgproc.COLOR_RGBA2GRAY)
        val k = 960.0 / 3168.0
        Imgproc.resize(m, m, Size(0.0, 0.0), k, k, Imgproc.INTER_AREA)
        return m
    }

    private fun best(frame: Mat, tpl: Mat): Double {
        var best = 0.0
        val res = Mat()
        for (s in scales) {
            val t = Mat()
            Imgproc.resize(tpl, t, Size(0.0, 0.0), s, s, Imgproc.INTER_AREA)
            if (t.cols() < frame.cols() && t.rows() < frame.rows() && t.cols() > 8 && t.rows() > 8) {
                Imgproc.matchTemplate(frame, t, res, Imgproc.TM_CCOEFF_NORMED)
                val v = Core.minMaxLoc(res).maxVal
                if (v > best) best = v
            }
            t.release()
        }
        res.release()
        return best
    }

    fun process(gray: Mat, now: Long): Result {
        if (gray.cols() < gray.rows()) return Result(0.0, 0.0, false, isOpen) // портретная ориентация

        val thrOpen = prefs.getInt("thr_open", 62) / 100.0
        val thrClosed = prefs.getInt("thr_closed", 60) / 100.0

        val o = best(gray, openT)
        val c = best(gray, closedT)

        if (c >= thrClosed && c > o) armedUntil = now + 12_000

        var counted = false
        if (o >= thrOpen) {
            openFrames++
            missFrames = 0
            if (!isOpen && openFrames >= 2) {
                isOpen = true
                if (now < armedUntil && now - lastCountAt > 3_000) {
                    counted = true
                    lastCountAt = now
                    armedUntil = 0
                }
            }
        } else {
            openFrames = 0
            if (isOpen) {
                missFrames++
                if (missFrames >= 6) isOpen = false
            }
        }
        return Result(o, c, counted, isOpen)
    }
}
