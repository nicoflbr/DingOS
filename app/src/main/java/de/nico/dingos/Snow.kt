package de.nico.dingos

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import java.util.Random

/** Falling snow in front of a dark green evening with snow-covered hills. Only animates while it is attached. */
class Snow(c: Context) : View(c) {
    private class Flake(val x: Float, val start: Float, val size: Float, val speed: Float, val sway: Float, val phase: Float, val alpha: Int)

    private val rnd = Random()
    private val flakes = List(170) {
        val near = rnd.nextFloat().let { it * it } // Few large flakes, many small ones
        Flake(rnd.nextFloat(), rnd.nextFloat(), 6f + 20f * near, 35f + 85f * near, 8f + 22f * rnd.nextFloat(), rnd.nextFloat() * 6.28f, (90 + 150 * rnd.nextFloat()).toInt())
    }
    private val soft = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also {
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        q.shader = RadialGradient(24f, 24f, 24f, intArrayOf(-1, 0xE6FFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(it).drawCircle(24f, 24f, 24f, q)
    }
    private val sky = Paint(); private val hill = Paint(Paint.ANTI_ALIAS_FLAG); private val q = Paint(Paint.FILTER_BITMAP_FLAG)
    private val back = Path(); private val front = Path(); private val box = RectF()
    private val begin = SystemClock.uptimeMillis()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val x = w.toFloat(); val y = h.toFloat()
        sky.shader = LinearGradient(0f, 0f, 0f, y, 0xFF14281F.toInt(), 0xFF2F5442.toInt(), Shader.TileMode.CLAMP)
        back.reset(); back.moveTo(0f, y * .86f); back.cubicTo(x * .25f, y * .76f, x * .45f, y * .90f, x * .65f, y * .84f); back.cubicTo(x * .8f, y * .79f, x * .9f, y * .80f, x, y * .84f); back.lineTo(x, y); back.lineTo(0f, y); back.close()
        front.reset(); front.moveTo(0f, y * .94f); front.cubicTo(x * .2f, y * .97f, x * .4f, y * .87f, x * .62f, y * .91f); front.cubicTo(x * .8f, y * .95f, x * .9f, y * .93f, x, y * .90f); front.lineTo(x, y); front.lineTo(0f, y); front.close()
    }

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), sky)
        hill.color = 0xFFB9C6BD.toInt(); c.drawPath(back, hill)
        hill.color = 0xFFF4EFE4.toInt(); c.drawPath(front, hill)
        val t = (SystemClock.uptimeMillis() - begin) / 1000f; val span = height + 60f
        for (f in flakes) {
            val y = (f.start * span + f.speed * t) % span - 30f
            val x = f.x * width + f.sway * Math.sin((t * 0.7f + f.phase).toDouble()).toFloat()
            q.alpha = f.alpha; box.set(x - f.size / 2, y - f.size / 2, x + f.size / 2, y + f.size / 2)
            c.drawBitmap(soft, null, box, q)
        }
        postInvalidateOnAnimation()
    }
}
