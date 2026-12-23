package de.nico.dingos

import android.content.Context
import android.graphics.*
import android.media.MediaScannerConnection
import android.os.Environment
import java.io.File

const val W = 1280
const val H = 800
const val SIDE = 375
const val PAPER = 0xFFEBDCC3.toInt()

class Album(val key: String, val title: String, val files: List<String>)
class Scan(val albums: List<Album>, val heic: Int)

/** The frame starts in 1970 after power-on until it gets the time over Wi-Fi. Anything before 2026 counts as not set. */
fun clockSet() = System.currentTimeMillis() >= 1_767_225_600_000L

/** Finds photos in internal storage and prepares them for the display. */
object Photos {
    val storage: File get() = Environment.getExternalStorageDirectory()
    val root: File get() = File(storage, "DingOS")
    val phoneDir: File get() = File(root, "Vom Handy")
    private val ext = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG or Paint.ANTI_ALIAS_FLAG)

    /**
     * Renames the old photo folder "Bilderrahmen" to "DingOS". Never deletes photos.
     * An empty DingOS folder is removed first. If DingOS has content, the old folder is left alone.
     * Needs the storage permission.
     */
    fun migrate(c: Context) {
        val old = File(storage, "Bilderrahmen")
        if (!old.isDirectory) return
        if (root.isDirectory && root.list()?.isEmpty() == true) root.delete()
        if (root.exists()) return
        val before = old.walk().filter { it.isFile }.map { it.path }.toList()
        if (!old.renameTo(root)) return
        val after = before.map { root.path + it.removePrefix(old.path) }
        MediaScannerConnection.scanFile(c, (before + after).toTypedArray(), null, null)
    }

    fun prepareFolder(c: Context) {
        root.mkdirs()
        // The text file makes the folder show up in Windows Explorer (MTP only knows scanned files)
        val f = File(root, "Anleitung.txt")
        if (!f.exists()) f.writeText(
            "Fotos hier hineinkopieren (JPG, PNG oder WEBP).\r\n" +
                "Jeder Unterordner wird ein eigenes Album.\r\n" +
                "HEIC-Dateien vom iPhone kann der Rahmen nicht anzeigen, vorher in JPG umwandeln.\r\n"
        )
        MediaScannerConnection.scanFile(c, arrayOf(f.path), null, null)
    }

    fun scan(favs: Set<String>): Scan {
        var heic = 0
        fun pics(d: File, deep: Boolean): List<String> {
            val out = ArrayList<String>()
            d.listFiles()?.sortedBy { it.name.lowercase() }?.forEach {
                if (it.name.startsWith(".")) return@forEach
                if (it.isDirectory) { if (deep) out += pics(it, true) }
                else when (it.extension.lowercase()) {
                    in ext -> if (it.length() > 0) out += it.path
                    "heic", "heif" -> heic++
                }
            }
            return out
        }
        val albums = ArrayList<Album>()
        val old = pics(storage, false)
        val loose = pics(root, false)
        root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }?.forEach {
            val p = pics(it, true)
            if (p.isNotEmpty()) albums += Album("dir:" + it.name, it.name, p)
        }
        if (old.isNotEmpty()) albums += Album("alt", "Bisherige Fotos", old)
        val all = loose + albums.flatMap { it.files }
        val fav = all.filter { it in favs }
        if (fav.isNotEmpty()) albums.add(0, Album("fav", "Favoriten", fav))
        albums.add(0, Album("alle", "Alle Fotos", all))
        return Scan(albums, heic)
    }

    /** Rotation for files it cannot be written into (PNG, WEBP and others) */
    val extra = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun turn(path: String) = when (Exif.read(path).orientation) { 3, 4 -> 180; 5, 6 -> 90; 7, 8 -> 270; else -> 0 }
    private fun rotation(path: String) = (turn(path) + (extra[path] ?: 0)) % 360

    /** Rotates 90 degrees clockwise, for JPG permanently in the file and without quality loss */
    fun rotate(c: Context, path: String) {
        val next = when (turn(path)) { 0 -> 6; 90 -> 3; 180 -> 8; else -> 1 }
        val ok = try { Exif.writeOrientation(path, next) } catch (e: Exception) { android.util.Log.w("dingos", "Drehen: $e"); false }
        if (ok) changed(c, listOf(path)) else extra[path] = ((extra[path] ?: 0) + 90) % 360
    }

    /** Capture date for display (empty if unreliable) and rough position, rounded to about 1 km */
    fun caption(path: String): Pair<String, String?> { val e = Exif.read(path); return date(e) to e.lat?.let { String.format(java.util.Locale.US, "%.2f,%.2f", it, e.lon) } }
    /** Capture day as yyyymmdd, 0 if unreliable */
    fun day(path: String): Int = Exif.read(path).date?.let { java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(it).toInt() } ?: 0
    private fun date(e: Exif): String = e.date?.let { java.text.SimpleDateFormat("d. MMMM yyyy", java.util.Locale.GERMANY).format(it) } ?: ""

    /** Loads scaled down and correctly rotated, at least minW x minH (if the original is large enough). */
    private fun load(path: String, minW: Int, minH: Int): Pair<Bitmap, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        val rot = rotation(path)
        val w = if (rot % 180 == 0) o.outWidth else o.outHeight
        val h = if (rot % 180 == 0) o.outHeight else o.outWidth
        // Portrait photos are shown whole, so the height is enough
        var s = 1
        val portrait = w * 1f / h < minW * 0.75f / minH
        while (h / (s * 2) >= minH && (portrait || w / (s * 2) >= minW)) s *= 2
        while (w.toLong() / s * (h / s) > 8_000_000L) s *= 2
        o.inJustDecodeBounds = false
        o.inSampleSize = s
        val b = try { BitmapFactory.decodeFile(path, o) } catch (e: OutOfMemoryError) { null } ?: return null
        return b to rot
    }

    private fun draw(c: Canvas, b: Bitmap, rot: Int, scale: Float, w: Int, h: Int) {
        val m = Matrix()
        m.postTranslate(-b.width / 2f, -b.height / 2f)
        m.postRotate(rot.toFloat())
        m.postScale(scale, scale)
        m.postTranslate(w / 2f, h / 2f)
        c.drawBitmap(b, m, paint)
    }

    /** Scale for an area of width w: fill it, unless too much would be lost, then show the whole photo */
    fun scale(bw: Float, bh: Float, w: Int): Float {
        val cover = maxOf(w / bw, H / bh); val fit = minOf(w / bw, H / bh)
        return if (fit / cover >= 0.74f) cover else fit
    }

    /** Blur: three box passes per direction, looks like a Gaussian blur */
    private fun smooth(b: Bitmap) {
        val w = b.width; val h = b.height; var p = IntArray(w * h); var o = IntArray(w * h); val rad = 9; val n = 2 * rad + 1
        b.getPixels(p, 0, w, 0, 0, w, h)
        fun pass(lines: Int, len: Int, step: Int, next: Int) {
            for (l in 0 until lines) {
                val s = l * next; var r = 0; var g = 0; var u = 0
                fun at(i: Int) = p[s + i.coerceIn(0, len - 1) * step]
                for (i in -rad..rad) { val c = at(i); r += c shr 16 and 255; g += c shr 8 and 255; u += c and 255 }
                for (i in 0 until len) {
                    o[s + i * step] = (255 shl 24) or (r / n shl 16) or (g / n shl 8) or (u / n)
                    val a = at(i + rad + 1); val z = at(i - rad)
                    r += (a shr 16 and 255) - (z shr 16 and 255); g += (a shr 8 and 255) - (z shr 8 and 255); u += (a and 255) - (z and 255)
                }
            }
            val t = p; p = o; o = t
        }
        repeat(3) { pass(h, w, 1, w); pass(w, h, w, 1) }
        b.setPixels(p, 0, w, 0, 0, w, h)
    }

    /** Loads a photo for the slideshow, large enough for both views */
    fun compose(path: String): Pic? {
        val (b, rot) = load(path, 1600, 1000) ?: return null
        val bw = if (rot % 180 == 0) b.width else b.height
        val bh = if (rot % 180 == 0) b.height else b.width
        val a = scale(bw * 1f, bh * 1f, W - SIDE); val z = scale(bw * 1f, bh * 1f, W)
        fun fills(s: Float, w: Int) = bw * s >= w - 0.5f && bh * s >= H - 0.5f
        val full = fills(a, W - SIDE) && fills(z, W)
        // Fine details flicker less during the slow zoom if the image is slightly larger
        val need = maxOf(a, z)
        val s = if (full) minOf(need * 1.25f, maxOf(need, 1f)) else need
        val out = Bitmap.createBitmap(Math.round(bw * s).coerceAtLeast(1), Math.round(bh * s).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(out), b, rot, s, out.width, out.height)
        var small: Bitmap? = null
        if (!full) {
            val k = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888)
            draw(Canvas(k), b, rot, maxOf(160f / bw, 100f / bh), 160, 100)
            Canvas(k).drawColor(0x59000000)
            smooth(k)
            small = k
        }
        b.recycle()
        out.setHasAlpha(false); out.prepareToDraw(); small?.prepareToDraw()
        return Pic(out, small)
    }

    // ---------- Manage ----------
    fun cleanName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().trimStart('.').trimEnd('.').trim().take(40)

    /** Folder for a name, existing ones regardless of upper and lower case */
    private fun dir(name: String) = root.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(name, true) } ?: File(root, name)

    private fun changed(c: Context, l: Collection<String>) { if (l.isNotEmpty()) MediaScannerConnection.scanFile(c, l.toTypedArray(), null, null) }
    private fun dropEmpty(l: Collection<File?>) = l.filterNotNull().toSet().forEach { if (it.parentFile == root && it != phoneDir && it.list()?.isEmpty() == true) it.delete() }

    /** Deletes photos permanently, returns the deleted paths */
    fun delete(c: Context, paths: List<String>): List<String> {
        val ok = paths.filter { val f = File(it); f.delete() || !f.exists() }
        dropEmpty(ok.map { File(it).parentFile }); changed(c, ok)
        return ok
    }

    /** Moves photos into an album (null: loose, no album) without overwriting anything. Result: old path -> new path */
    fun move(c: Context, paths: List<String>, album: String?): Map<String, String> {
        val d = if (album == null) root else dir(album); d.mkdirs()
        val out = LinkedHashMap<String, String>()
        for (p in paths) {
            val f = File(p); if (f.parentFile == d) continue
            var t = File(d, f.name); var n = 2
            while (t.exists()) t = File(d, "${f.nameWithoutExtension} (${n++}).${f.extension}")
            if (f.renameTo(t)) out[p] = t.path
        }
        dropEmpty(out.keys.map { File(it).parentFile } + d); changed(c, out.keys + out.values.toList())
        return out
    }

    /** Renames an album, null if the name is already taken */
    fun rename(c: Context, old: String, new: String): Map<String, String>? {
        val a = File(root, old); val b = File(root, new)
        if (dir(new).let { it.exists() && it != a && !it.name.equals(old, true) }) return null
        val files = a.walk().filter { it.isFile }.map { it.path }.toList()
        if (!a.renameTo(b)) return null
        val m = files.associateWith { b.path + it.removePrefix(a.path) }
        changed(c, m.keys + m.values.toList())
        return m
    }

    fun thumb(path: String, w: Int, h: Int): Bitmap? {
        val (b, rot) = load(path, w, h) ?: return null
        val bw = if (rot % 180 == 0) b.width else b.height
        val bh = if (rot % 180 == 0) b.height else b.width
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        draw(Canvas(out), b, rot, maxOf(w * 1f / bw, h * 1f / bh), w, h)
        b.recycle()
        return out
    }
}
