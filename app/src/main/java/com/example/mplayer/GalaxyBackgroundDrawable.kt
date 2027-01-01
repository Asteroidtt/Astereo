package com.example.mplayer

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import java.util.Random

class GalaxyBackgroundDrawable : Drawable() {
    private data class Star(
        val x: Float,
        val y: Float,
        val radius: Float,
        val alpha: Int,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stars = List(110) {
        val random = starRandom
        Star(
            x = random.nextFloat(),
            y = random.nextFloat(),
            radius = 0.45f + random.nextFloat() * 1.15f,
            alpha = 45 + random.nextInt(145),
        )
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        val saveCount = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())

        paint.shader = LinearGradient(
            0f,
            0f,
            width,
            height,
            intArrayOf(Color.rgb(8, 24, 53), Color.rgb(5, 11, 24), Color.rgb(16, 10, 35)),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = RadialGradient(
            width * 0.9f,
            height * 0.22f,
            width * 0.82f,
            intArrayOf(0x44356FE8, 0x00356FE8),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = RadialGradient(
            width * 0.88f,
            height * 0.88f,
            width * 0.7f,
            intArrayOf(0x3D8D2E8A, 0x008D2E8A),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = null
        stars.forEach { star ->
            paint.color = Color.argb(star.alpha, 224, 238, 255)
            canvas.drawCircle(star.x * width, star.y * height, star.radius, paint)
        }
        canvas.restoreToCount(saveCount)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    private companion object {
        val starRandom = Random(0xA57E0L)
    }
}
