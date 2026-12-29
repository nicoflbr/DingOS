package de.nico.dingos

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** A newer version on GitHub, sha is the SHA-256 that GitHub publishes for the file */
data class Release(val version: String, val url: String, val sha: String, val size: Int)

/** broken: the file itself is unusable, so the automatic update must not try it forever. Being offline is not. */
class UpdateError(message: String, val broken: Boolean = false) : IOException(message)

/**
 * New versions from the project's releases on GitHub. Nothing is requested unless somebody taps the button or
 * switches automatic updates on. Android always asks before installing, the app has no rights to do it silently.
 */
object Update {
    private const val LATEST = "https://api.github.com/repos/nicoflbr/DingOS/releases/latest"
    private const val MAX_APK = 30_000_000
    private const val TRIES = 2 // Downloads or installations of a broken version
    private const val ASKS = 3 // Times the automatic update shows the dialog of a version, at most once a day

    /** Shows the result of an installation, set while the activity exists */
    var tell: ((String) -> Unit)? = null

    // ---------- Pure checks, covered by UpdateTest ----------
    private fun parts(v: String) = if (Regex("\\d{1,6}(\\.\\d{1,6}){1,2}").matches(v)) v.split(".").map { it.toInt() } + 0 else null

    /** "1.10" is newer than "1.9". Anything that is not a plain version number is never newer. */
    fun newer(v: String, than: String): Boolean {
        val a = parts(v) ?: return false; val b = parts(than) ?: return false
        for (i in 0..2) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    fun allowed(u: URL) = u.protocol == "https" && u.port in listOf(-1, 443) && u.userInfo == null &&
        (u.host == "github.com" || u.host == "api.github.com" || u.host.endsWith(".githubusercontent.com"))

    /** The newer release from GitHub's answer, null if the installed version is up to date */
    fun parse(json: String, installed: String): Release? {
        try {
            val r = JSONObject(json); val v = r.getString("tag_name").removePrefix("v")
            if (parts(v) == null) throw JSONException("tag")
            if (!newer(v, installed) || r.optBoolean("draft") || r.optBoolean("prerelease")) return null
            val l = r.getJSONArray("assets")
            val a = (0 until l.length()).map { l.getJSONObject(it) }.first { it.getString("name") == "dingos-$v.apk" }
            val sha = Regex("sha256:([0-9a-f]{64})").matchEntire(a.optString("digest"))!!.groupValues[1]
            val size = a.getInt("size")
            if (size !in 1..MAX_APK || !allowed(URL(a.getString("browser_download_url")))) throw JSONException("asset")
            return Release(v, a.getString("browser_download_url"), sha, size)
        } catch (e: Exception) { throw UpdateError("Die Antwort von GitHub ist nicht lesbar") }
    }

    fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    // ---------- Network ----------
    private fun fetch(c: Context, address: String, limit: Int): ByteArray {
        var u = URL(address)
        // Redirects are followed by hand, so every single address is checked
        repeat(5) {
            if (!allowed(u)) throw UpdateError("Der Download führt zu einer fremden Adresse", true)
            val con = u.openConnection() as HttpsURLConnection
            try {
                con.sslSocketFactory = Weather.ssl(c)
                con.instanceFollowRedirects = false
                con.setRequestProperty("User-Agent", "DingOS")
                con.connectTimeout = 15000; con.readTimeout = 15000
                val code = try { con.responseCode } catch (e: IOException) { throw UpdateError("GitHub ist nicht erreichbar") }
                if (code in listOf(301, 302, 303, 307, 308)) { u = URL(u, con.getHeaderField("Location") ?: ""); return@repeat }
                if (code != 200) throw UpdateError("GitHub antwortet mit Fehler $code")
                val out = ByteArrayOutputStream(); val b = ByteArray(16384)
                try { con.inputStream.use { while (true) { val n = it.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > limit) throw UpdateError("Der Download ist zu groß", true) } } }
                catch (e: UpdateError) { throw e } catch (e: IOException) { throw UpdateError("Die Verbindung zu GitHub ist abgebrochen") }
                return out.toByteArray()
            } finally { con.disconnect() }
        }
        throw UpdateError("Der Download wird zu oft umgeleitet", true)
    }

    fun check(c: Context): Release? = parse(fetch(c, LATEST, 2_000_000).toString(Charsets.UTF_8), BuildConfig.VERSION_NAME)

    // ---------- File ----------
    private fun dir(c: Context) = File(c.cacheDir, "update")
    private fun file(c: Context, r: Release) = File(dir(c), "dingos-${r.version}.apk")

    /** Removes installed, older and unfinished files */
    fun tidy(c: Context) { dir(c).listFiles()?.forEach { if (!newer(it.name.removePrefix("dingos-").removeSuffix(".apk"), BuildConfig.VERSION_NAME)) it.delete() } }

    /** Downloads and checks the file, if that has not happened yet */
    fun load(c: Context, r: Release) {
        if (intact(c, r) != null) return
        dir(c).deleteRecursively(); dir(c).mkdirs()
        // Room for the file, Android's own copy and the installed app
        if (dir(c).usableSpace < r.size * 4L + 20_000_000) throw UpdateError("Zu wenig Speicherplatz für das Update")
        val b = fetch(c, r.url, r.size)
        if (sha(b) != r.sha) throw UpdateError("Der Download ist beschädigt und wurde verworfen", true)
        val part = File(dir(c), "part")
        try { part.writeBytes(b); if (!part.renameTo(file(c, r))) throw IOException() }
        catch (e: IOException) { part.delete(); throw UpdateError("Das Update konnte nicht gespeichert werden") }
        try { verify(c, r) } catch (e: UpdateError) { file(c, r).delete(); throw e }
    }

    private fun intact(c: Context, r: Release): ByteArray? = try { file(c, r).takeIf { it.length() == r.size.toLong() }?.readBytes()?.takeIf { sha(it) == r.sha } } catch (e: IOException) { null }

    /** Same app, same key, really newer. Android checks the key again, but only after the question. */
    @Suppress("DEPRECATION")
    private fun verify(c: Context, r: Release) {
        val m = c.packageManager
        val i = m.getPackageArchiveInfo(file(c, r).path, PackageManager.GET_SIGNATURES) ?: throw UpdateError("Das Update ist keine lesbare App", true)
        if (i.packageName != c.packageName) throw UpdateError("Das Update gehört zu einer anderen App", true)
        val old = m.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES).signatures?.toSet()
        if (old.isNullOrEmpty() || i.signatures?.toSet() != old) throw UpdateError("Das Update ist mit einem anderen Schlüssel signiert", true)
        if (i.versionName != r.version || i.versionCode <= BuildConfig.VERSION_CODE) throw UpdateError("Das Update ist nicht neuer als diese Version", true)
    }

    // ---------- Installation ----------
    /** Hands the checked bytes to Android, which then shows its own dialog */
    fun install(c: Context, r: Release) {
        val b = intact(c, r) ?: throw UpdateError("Der Download fehlt, bitte noch einmal versuchen")
        verify(c, r)
        val pi = c.packageManager.packageInstaller
        try {
            pi.mySessions.forEach { pi.abandonSession(it.sessionId) } // Left over from a question nobody answered
            val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(c.packageName); setSize(b.size.toLong()) })
            try {
                pi.openSession(id).use { s ->
                    s.openWrite("dingos.apk", 0, b.size.toLong()).use { it.write(b); s.fsync(it) }
                    prefs(c).edit().putString("updSha", r.sha).putBoolean("updRestart", true).commit()
                    s.commit(PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
                }
            } catch (e: Exception) { try { pi.abandonSession(id) } catch (x: Exception) { }; throw e }
        } catch (e: Exception) { android.util.Log.w("dingos", "Update: $e"); prefs(c).edit().remove("updRestart").apply(); throw UpdateError("Die Installation konnte nicht gestartet werden", true) }
    }

    @Suppress("DEPRECATION")
    fun result(c: Context, i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            try { c.startActivity(i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
            catch (e: Exception) { android.util.Log.w("dingos", "Update: $e") }
        }
        if (status == PackageInstaller.STATUS_SUCCESS) return
        prefs(c).edit().remove("updRestart").apply()
        if (status == PackageInstaller.STATUS_FAILURE_ABORTED) { tell?.invoke("Nicht installiert. Nachholen in den Einstellungen"); return }
        android.util.Log.w("dingos", "Update: $status ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        prefs(c).getString("updSha", null)?.let { failed(c, it) }
        tell?.invoke(if (status == PackageInstaller.STATUS_FAILURE_STORAGE) "Zu wenig Speicherplatz für das Update" else "Das Update konnte nicht installiert werden")
    }

    /** The update ends the app. As the home screen it comes back on its own, otherwise it is started here. */
    fun replaced(c: Context) {
        tidy(c)
        if (!prefs(c).getBoolean("updRestart", false)) return // Installed from the PC
        prefs(c).edit().remove("updRestart").apply()
        c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------- Limits of the automatic update, counted per file ----------
    private fun prefs(c: Context) = c.getSharedPreferences("update", Context.MODE_PRIVATE)
    private fun count(c: Context, key: String, sha: String) = prefs(c).getString(key, "")!!.split("|").let { if (it[0] == sha) it[1].toInt() else 0 }
    private fun add(c: Context, key: String, sha: String) = prefs(c).edit().putString(key, "$sha|${count(c, key, sha) + 1}").apply()

    fun failed(c: Context, sha: String) = add(c, "updFailed", sha)
    fun worthIt(c: Context, r: Release) = count(c, "updFailed", r.sha) < TRIES

    /** May the dialog come up on its own? day as yyyymmdd */
    fun mayAsk(c: Context, r: Release, day: Int) = worthIt(c, r) && count(c, "updAsked", r.sha) < ASKS && prefs(c).getInt("updDay", 0) != day
    fun asked(c: Context, r: Release, day: Int) { add(c, "updAsked", r.sha); prefs(c).edit().putInt("updDay", day).apply() }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Update.replaced(c) else Update.result(c, i)
}
