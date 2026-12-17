package com.sonicdownloader.mobile

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.min

/** Only the cached vinyl layer rotates. The halo and SONIC emblem stay still. */
internal class SonicDisc(context: Context) : FrameLayout(context) {
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disc = object : View(context) {
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rim = SweepGradient(0f, 0f, intArrayOf(0xff70f5ff.toInt(), 0xff8279ff.toInt(),
            0xffff67ce.toInt(), 0xff8471ff.toInt(), 0xff70f5ff.toInt()), null)
        override fun onDraw(canvas: Canvas) {
            val r = width * .48f
            if (r <= 0) return
            canvas.translate(width / 2f, height / 2f)
            ink.color = 0xff0a1024.toInt()
            canvas.drawCircle(0f, 0f, r, ink)
            ink.style = Paint.Style.STROKE
            ink.strokeWidth = r * .005f
            ink.color = 0x403f5986
            for (i in 11..21) canvas.drawCircle(0f, 0f, r * i / 23, ink)
            ink.alpha = 230
            ink.shader = rim
            ink.strokeWidth = .012f * r
            canvas.drawCircle(0f, 0f, r, ink)
            canvas.drawCircle(0f, 0f, .43f * r, ink)
            ink.strokeWidth = .009f * r
            repeat(100) {
                val bar = if (it % 10 == 0) .86f else .94f
                canvas.drawLine(0f, bar * r, 0f, r * .975f, ink)
                canvas.rotate(3.6f)
            }
            ink.shader = null
            ink.style = Paint.Style.FILL
        }
    }
    private val mark = ImageView(context).apply { setImageResource(R.drawable.ic_sonic_mark) }
    private val turn = ObjectAnimator.ofFloat(disc, ROTATION, 0f, 360f).apply {
        repeatCount = ValueAnimator.INFINITE
        duration = 18000
        interpolator = LinearInterpolator()
    }

    init {
        setWillNotDraw(false)
        addView(disc, LayoutParams(0, 0, Gravity.CENTER))
        addView(mark, LayoutParams(0, 0, Gravity.CENTER))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (min(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec)) * .87f).toInt()
        disc.layoutParams.apply { width = size; height = size }
        mark.layoutParams.apply { width = size * 2 / 5; height = width }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val radius = min(w, h) * .54f
        if (radius > 0) halo.shader = RadialGradient(w / 2f, h / 2f, radius,
            intArrayOf(0x2068edff, 0x76565bff, 0x0068edff), floatArrayOf(0f, .69f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), halo)
    }

    fun spinning(active: Boolean) {
        if (active && !turn.isStarted) turn.start()
        else if (active && turn.isPaused) turn.resume()
        else if (!active && turn.isStarted) turn.pause()
    }

    override fun onDetachedFromWindow() {
        turn.cancel()
        super.onDetachedFromWindow()
    }
}
