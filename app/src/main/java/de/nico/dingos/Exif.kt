package de.nico.dingos

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.*

/**
 * Reads orientation, capture date and GPS position from JPG and WEBP.
 * The date only counts if the camera wrote it itself: with exposure values and a plausible time.
 * Photos from WhatsApp, screenshots and scans lack this and therefore stay undated.
 */
class Exif(val orientation: Int, val date: Date?, val lat: Double? = null, val lon: Double? = null) {
    companion object {
        private val none = Exif(1, null)

        fun read(path: String): Exif = try { block(path)?.let { parse(it) } ?: none } catch (e: Exception) { none }

        /** Returns the TIFF data of the EXIF block */
        private fun block(path: String): ByteArray? = RandomAccessFile(path, "r").use { f ->
            val head = ByteArray(12); f.readFully(head)
            fun take(n: Int): ByteArray { val b = ByteArray(n.coerceAtMost(1 shl 20)); f.readFully(b); return b }
            fun strip(b: ByteArray) = if (b.size > 6 && String(b, 0, 4, Charsets.ISO_8859_1) == "Exif") b.copyOfRange(6, b.size) else b
            if (head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()) {
                f.seek(2)
                while (true) {
                    if (f.read() != 0xFF) return null
                    var m = f.read(); while (m == 0xFF) m = f.read()
                    if (m == 0xDA || m == 0xD9 || m < 0) return null
                    val len = f.readUnsignedShort() - 2; val pos = f.filePointer
                    if (m == 0xE1 && len > 14) { val b = take(len); if (String(b, 0, 4, Charsets.ISO_8859_1) == "Exif") return strip(b) }
                    f.seek(pos + len)
                }
            }
            if (String(head, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP") {
                while (f.filePointer + 8 <= f.length()) {
                    val id = String(take(4), Charsets.ISO_8859_1); val len = Integer.reverseBytes(f.readInt()); val pos = f.filePointer
                    if (len < 0) return null
                    if (id == "EXIF") return strip(take(len))
                    f.seek(pos + len + (len and 1))
                }
            }
            null
        }

        /**
         * Writes the orientation into a JPG, the image data itself stays untouched.
         * false if the file is not a suitable JPG.
         */
        fun writeOrientation(path: String, v: Int): Boolean {
            val file = File(path)
            var at = -1L; var old = 0; var tiff: ByteArray? = null // Position and length of the existing EXIF block
            RandomAccessFile(file, "rw").use { f ->
                if (f.length() < 12 || f.readUnsignedShort() != 0xFFD8) return false
                while (true) {
                    val start = f.filePointer
                    if (f.read() != 0xFF) return false
                    var m = f.read(); while (m == 0xFF) m = f.read()
                    if (m == 0xDA || m == 0xD9 || m < 0) break
                    val len = f.readUnsignedShort(); val pos = f.filePointer
                    if (m == 0xE1 && len > 16) {
                        val b = ByteArray(len - 2); f.readFully(b)
                        if (String(b, 0, 4, Charsets.ISO_8859_1) == "Exif") { at = start; old = (pos + len - 2 - start).toInt(); tiff = b.copyOfRange(6, b.size) }
                        if (tiff != null) {
                            val t = tiff!!; val little = t[0] == 'I'.code.toByte()
                            val bb = ByteBuffer.wrap(t).order(if (little) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
                            val ifd = bb.getInt(4); val n = bb.getShort(ifd).toInt() and 0xFFFF
                            val e = (0 until n).map { ifd + 2 + it * 12 }.firstOrNull { bb.getShort(it) == 0x0112.toShort() }
                            if (e != null) { // Change the existing value in place
                                f.seek(pos + 6 + e + 8); f.write(if (little) byteArrayOf(v.toByte(), 0) else byteArrayOf(0, v.toByte())); return true
                            }
                            break
                        }
                    }
                    f.seek(pos + len - 2)
                }
            }
            // Add an entry: the extended directory goes to the end, all other references stay valid
            val t = tiff ?: byteArrayOf(0x4D, 0x4D, 0, 42, 0, 0, 0, 8, 0, 0, 0, 0, 0, 0)
            val src = ByteBuffer.wrap(t).order(if (t[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            val ifd = src.getInt(4); val n = src.getShort(ifd).toInt() and 0xFFFF; val pad = t.size and 1
            val out = ByteBuffer.allocate(t.size + pad + 2 + (n + 1) * 12 + 4).order(src.order())
            out.put(t); if (pad == 1) out.put(0); out.putShort((n + 1).toShort())
            val own = ByteBuffer.allocate(12).order(src.order()).putShort(0x0112).putShort(3).putInt(1).putShort(v.toShort()).putShort(0).array()
            var done = false
            for (i in 0 until n) {
                val e = ifd + 2 + i * 12
                if (!done && (src.getShort(e).toInt() and 0xFFFF) > 0x0112) { out.put(own); done = true }
                out.put(t, e, 12)
            }
            if (!done) out.put(own)
            out.putInt(src.getInt(ifd + 2 + n * 12)); out.putInt(4, t.size + pad)
            val seg = out.array(); if (seg.size + 8 > 0xFFFF) return false
            val tmp = File(file.parentFile, ".${file.name}.tmp")
            try {
                RandomAccessFile(file, "r").use { f -> tmp.outputStream().buffered(1 shl 16).use { o ->
                    val cut = if (at < 0) 2L else at; val b = ByteArray(1 shl 16)
                    fun copy(n: Long) { var k = n; while (k > 0) { val r = f.read(b, 0, minOf(k, b.size.toLong()).toInt()); if (r < 0) throw java.io.EOFException(); o.write(b, 0, r); k -= r } }
                    copy(cut)
                    o.write(0xFF); o.write(0xE1); o.write(seg.size + 8 shr 8); o.write(seg.size + 8 and 255)
                    o.write("Exif".toByteArray()); o.write(0); o.write(0); o.write(seg)
                    f.seek(cut + old); copy(f.length() - cut - old)
                } }
                return tmp.length() == file.length() - old + seg.size + 10 && read(tmp.path).orientation == v && tmp.renameTo(file)
            } finally { tmp.delete() }
        }

        private fun parse(t: ByteArray): Exif {
            val b = ByteBuffer.wrap(t).order(if (t[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            fun ifd(off: Int): Map<Int, Int> { // Tag to entry position
                val n = b.getShort(off).toInt() and 0xFFFF
                return (0 until n.coerceAtMost(500)).map { off + 2 + it * 12 }.filter { it + 12 <= t.size }.associateBy { b.getShort(it).toInt() and 0xFFFF }
            }
            fun str(e: Int?): String {
                e ?: return ""
                val n = b.getInt(e + 4); val o = if (n <= 4) e + 8 else b.getInt(e + 8)
                if (n <= 0 || o < 0 || o + n > t.size) return ""
                return String(t, o, n, Charsets.ISO_8859_1).trim('\u0000', ' ')
            }
            val main = ifd(b.getInt(4))
            val ori = main[0x0112]?.let { b.getShort(it + 8).toInt() } ?: 1
            var real = false
            val date = try {
                val x = main[0x8769]?.let { ifd(b.getInt(it + 8)) } ?: emptyMap()
                val camera = str(main[0x010F]).isNotEmpty() || str(main[0x0110]).isNotEmpty()
                val exposure = 0x829A in x || 0x829D in x || 0x8827 in x
                real = camera && exposure
                if (real) plausible(str(x[0x9003])) else null
            } catch (e: Exception) { null }
            val pos = try {
                val g = if (real) main[0x8825]?.let { ifd(b.getInt(it + 8)) } else null
                fun deg(tag: Int, ref: Int, neg: String): Double? {
                    val e = g?.get(tag) ?: return null
                    val o = b.getInt(e + 8); if (b.getInt(e + 4) != 3) return null
                    val v = (0..2).map { i -> val d = b.getInt(o + i * 8 + 4); if (d == 0) { if (i == 0) return null else 0.0 } else b.getInt(o + i * 8).toDouble() / d }
                    val x = v[0] + v[1] / 60 + v[2] / 3600
                    return if (str(g[ref]).startsWith(neg)) -x else x
                }
                val la = deg(2, 1, "S"); val lo = deg(4, 3, "W")
                if (la == null || lo == null || Math.abs(la) > 90 || Math.abs(lo) > 180 || (Math.abs(la) < 0.01 && Math.abs(lo) < 0.01)) null else la to lo
            } catch (e: Exception) { null }
            return Exif(ori, date, pos?.first, pos?.second)
        }

        /** Discards empty, impossible and typical default times (camera with an unset clock) */
        private fun plausible(s: String): Date? {
            val d = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply { isLenient = false }.parse(s) ?: return null
            val c = Calendar.getInstance().apply { time = d }
            if (c.get(Calendar.YEAR) < 1995 || (clockSet() && d.time > System.currentTimeMillis() + 86_400_000L)) return null
            val time = s.substring(11)
            if (time == "00:00:00") return null
            if (s.substring(5, 10) == "01:01" && c.get(Calendar.YEAR) <= 2012 && c.get(Calendar.HOUR_OF_DAY) == 0) return null
            return d
        }
    }
}
