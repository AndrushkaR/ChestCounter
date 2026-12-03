package com.example.chestcounter

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class Overlay(
    private val ctx: Context,
    initial: Int,
    private val onChange: (Int) -> Unit
) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val ui = Handler(Looper.getMainLooper())
    private val root = LinearLayout(ctx)
    private val countView = TextView(ctx)
    private val dbgView = TextView(ctx)
    private var count = initial

    private val lp = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = dp(260)
        y = dp(4)
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    init {
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(0x99000000.toInt())
        root.setPadding(dp(6), dp(2), dp(6), dp(2))

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        countView.apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        }
        row.addView(countView)
        row.addView(button("+1") { set(count + 1) })
        row.addView(button("−1") { set(maxOf(0, count - 1)) })
        row.addView(button("0 (долго)") { }.also { it.setOnLongClickListener { set(0); true } })

        dbgView.apply {
            setTextColor(0xFFCCCCCC.toInt())
            textSize = 9f
        }
        root.addView(row)
        root.addView(dbgView)
        set(count)

        var ix = 0
        var iy = 0
        var dx = 0f
        var dy = 0f
        countView.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { ix = lp.x; iy = lp.y; dx = e.rawX; dy = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = ix + (e.rawX - dx).toInt()
                    lp.y = iy + (e.rawY - dy).toInt()
                    wm.updateViewLayout(root, lp)
                }
            }
            true
        }
    }

    private fun button(label: String, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setBackgroundColor(0x55FFFFFF)
            setOnClickListener { onClick() }
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            p.leftMargin = dp(6)
            layoutParams = p
        }

    private fun set(n: Int) {
        count = n
        countView.text = "📦 $n"
        onChange(n)
    }

    fun show() = ui.post { wm.addView(root, lp) }

    fun hide() = ui.post { try { wm.removeView(root) } catch (_: Exception) {} }

    fun increment() = ui.post { set(count + 1) }

    fun debug(s: String) = ui.post { dbgView.text = s }
}
