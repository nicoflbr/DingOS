package de.nico.bilderrahmen

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import java.io.*
import java.net.*
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Small web server that only runs while the page with the QR code is open on the frame.
 * Every address contains a new random key, without it there is only a 404.
 */
class UploadServer(private val ctx: Context, private val onPhoto: (Int) -> Unit) {
    val token: String = SecureRandom().let { r -> (1..12).map { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] }.joinToString("") }
    private val socket: ServerSocket = try { ServerSocket(8080) } catch (e: IOException) { ServerSocket(0) }
    val port: Int get() = socket.localPort
    private val pool = Executors.newFixedThreadPool(4)
    private val count = AtomicInteger()
    private val open = Collections.synchronizedSet(HashSet<Socket>())
    @Volatile private var running = true

    fun start() {
        Thread({
            while (running) {
                val s = try { socket.accept() } catch (e: IOException) { break }
                open += s
                try {
                    pool.execute { try { s.soTimeout = 20000; handle(s) } catch (e: Exception) { } finally { open -= s; try { s.close() } catch (e: IOException) { } } }
                } catch (e: Exception) { try { s.close() } catch (x: IOException) { } }
            }
        }, "upload").start()
    }

    fun stop() {
        running = false
        try { socket.close() } catch (e: IOException) { }
        synchronized(open) { open.toList() }.forEach { try { it.close() } catch (e: IOException) { } }
        pool.shutdownNow()
    }

    private fun line(i: InputStream): String {
        val b = StringBuilder()
        while (true) {
            val c = i.read()
            if (c < 0 || c == 10) break
            if (c != 13) b.append(c.toChar())
            if (b.length > 4096) throw IOException("Zeile zu lang")
        }
        return b.toString()
    }

    private fun reply(s: Socket, code: String, type: String, body: ByteArray) {
        s.getOutputStream().run {
            write("HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n".toByteArray())
            write(body); flush()
        }
    }

    private fun handle(s: Socket) {
        val i = BufferedInputStream(s.getInputStream(), 65536)
        val req = line(i).split(" ")
        var len = -1L
        for (n in 0 until 100) {
            val h = line(i)
            if (h.isEmpty()) break
            if (h.startsWith("content-length:", true)) len = h.substringAfter(":").trim().toLongOrNull() ?: -1
        }
        val path = req.getOrElse(1) { "" }.substringBefore("?")
        when {
            req[0] == "GET" && path == "/$token" -> reply(s, "200 OK", "text/html; charset=utf-8", ctx.assets.open("send.html").use { it.readBytes() })
            req[0] == "POST" && path == "/$token/photo" -> {
                val err = receive(i, len)
                if (err == null) { reply(s, "200 OK", "text/plain; charset=utf-8", "ok".toByteArray()); onPhoto(count.incrementAndGet()) }
                else reply(s, "400 Bad Request", "text/plain; charset=utf-8", err.toByteArray())
            }
            else -> reply(s, "404 Not Found", "text/plain; charset=utf-8", "Dieser Code ist nicht mehr gültig. Bitte am Rahmen neu öffnen.".toByteArray())
        }
    }

    /** null = saved, otherwise the error text */
    private fun receive(i: InputStream, len: Long): String? {
        if (len <= 0 || len > 40_000_000) return "Datei ist zu groß"
        if (Photos.storage.usableSpace < 300_000_000L + len) return "Der Speicher des Rahmens ist voll"
        val tmp = File.createTempFile("foto", ".tmp", ctx.cacheDir)
        try {
            tmp.outputStream().use { o ->
                val buf = ByteArray(65536)
                var left = len
                while (left > 0) {
                    val n = i.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                    if (n < 0) return "Übertragung abgebrochen"
                    o.write(buf, 0, n); left -= n
                }
            }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.path, o)
            val ext = when (o.outMimeType) { "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/webp" -> "webp"; else -> return "Dieses Format kann der Rahmen nicht anzeigen" }
            Photos.phoneDir.mkdirs()
            val name = SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.GERMANY).format(Date())
            synchronized(this) {
                var f = File(Photos.phoneDir, "$name.$ext"); var n = 2
                while (f.exists()) f = File(Photos.phoneDir, "$name-${n++}.$ext")
                val part = File(Photos.phoneDir, ".teil"); tmp.copyTo(part, true)
                if (!part.renameTo(f)) return "Speichern fehlgeschlagen"
                MediaScannerConnection.scanFile(ctx, arrayOf(f.path), null, null)
            }
            return null
        } finally { tmp.delete() }
    }
}
