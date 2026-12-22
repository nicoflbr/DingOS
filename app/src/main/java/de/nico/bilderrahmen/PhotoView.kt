package de.nico.bilderrahmen

import android.content.Context
import android.graphics.*
import android.view.View

/** Whole photo, already rotated, plus a small blurred background (only if needed) */
class Pic(val img: Bitmap, val blur: Bitmap?) {
    fun free() { img.recycle(); blur?.recycle() }
}

/** Draws a photo. open = 0: next to the panel, open = 1: full screen, fluid in between. */
class PhotoView(c: Context) : View(c) {
    var pic: Pic? = null; set(v) { field = v; invalidate() }
    var open = 0f; set(v) { field = v; if (pic != null) invalidate() }
    var zoom = 1f; set(v) { field = v; if (pic != null) invalidate() }
    private val q = Paint(Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix(); private val r = RectF()

    override fun onDraw(c: Canvas) {
        val p = pic ?: return
        val bw = p.img.width.toFloat(); val bh = p.img.height.toFloat()
        val a = Photos.scale(bw, bh, W - SIDE); val b = Photos.scale(bw, bh, W)
        val w = W - SIDE + SIDE * open
        // Photos shown whole stand still, only their background moves: hard edges would jitter while zooming
        val s = (a + (b - a) * open) * if (p.blur == null) zoom else 1f
        c.clipRect(0f, 0f, w, H.toFloat())
        val x = Math.round((w - bw * s) / 2).toFloat(); val y = Math.round((H - bh * s) / 2).toFloat()
        if (p.blur != null) {
            // Draw the background only beside the photo, nothing twice: keeps the crossfade smooth
            r.set(w / 2 - W / 2 * zoom, H / 2 - H / 2 * zoom, w / 2 + W / 2 * zoom, H / 2 + H / 2 * zoom)
            strip(c, p.blur, 0f, 0f, x, H.toFloat()); strip(c, p.blur, w - x, 0f, w, H.toFloat())
            strip(c, p.blur, maxOf(x, 0f), 0f, minOf(w - x, w), y); strip(c, p.blur, maxOf(x, 0f), H - y, minOf(w - x, w), H.toFloat())
            m.setScale((w - 2 * x) / bw, (H - 2 * y) / bh); m.postTranslate(x, y); c.drawBitmap(p.img, m, q); return
        }
        m.setScale(s, s); m.postTranslate((w - bw * s) / 2, (H - bh * s) / 2)
        c.drawBitmap(p.img, m, q)
    }

    override fun hasOverlappingRendering() = false

    private fun strip(c: Canvas, b: Bitmap, x0: Float, y0: Float, x1: Float, y1: Float) {
        if (x1 <= x0 || y1 <= y0) return
        c.save(); c.clipRect(x0, y0, x1, y1); c.drawBitmap(b, null, r, q); c.restore()
    }
}
