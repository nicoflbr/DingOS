package de.nico.dingos

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.*

class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

/** Reading: temperature, WMO weather code (-1 = unknown), daytime, the source's own text */
class Wx(val temp: Int, val code: Int, val day: Boolean, own: String? = null) {
    val text: String = listOf("$temp °C", own ?: Weather.text(code)).filter { it.isNotEmpty() }.joinToString(", ")
}

/** Custom source: address plus paths to the fields in the JSON response, e.g. weather.0.id */
/** One forecast hour. prob in percent, mm as amount, depending on what the source provides (otherwise -1). */
class Hour(val at: Long, val temp: Int, val code: Int, val day: Boolean, val prob: Int, val mm: Double)

class Own(val name: String, val url: String, val header: String, val value: String, val temp: String, val cond: String)

class Source(val key: String, val name: String, val hint: String)

/** Weather services and Nominatim ask clients to identify themselves. Forks: please put your own address here. */
private const val AGENT = "DingOS/${BuildConfig.VERSION_NAME} (+https://github.com/nicoflbr/DingOS)"

/** Weather without an account, selectable source. Place search always uses Open-Meteo. Also place names for photos. Internet connections of the app live here, and in Update.kt. */
object Weather {
    val sources = listOf(
        Source("openmeteo", "Open-Meteo", "weltweit, bestes Modell je Ort"),
        Source("dwd", "Deutscher Wetterdienst", "Messwerte der nächsten Station, nur Deutschland, über Bright Sky"),
        Source("met", "MET Norway (yr.no)", "weltweit, norwegischer Wetterdienst"),
    )
    fun source(key: String?) = sources.firstOrNull { it.key == key } ?: sources[0]

    private var factory: SSLSocketFactory? = null

    private fun tm(ks: KeyStore?): X509TrustManager {
        val f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        f.init(ks)
        return f.trustManagers.first { it is X509TrustManager } as X509TrustManager
    }

    /** Android 6 does not know the Let's Encrypt root certificates, so they are bundled. GitHub needs them too. */
    fun ssl(c: Context): SSLSocketFactory = factory ?: run {
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        c.resources.openRawResource(R.raw.roots).use { s ->
            CertificateFactory.getInstance("X.509").generateCertificates(s).forEachIndexed { i, x -> ks.setCertificateEntry("r$i", x) }
        }
        val system = tm(null)
        val own = tm(ks)
        val both = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, t: String) = system.checkClientTrusted(chain, t)
            override fun checkServerTrusted(chain: Array<X509Certificate>, t: String) =
                try { system.checkServerTrusted(chain, t) } catch (e: CertificateException) { own.checkServerTrusted(chain, t) }
            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + own.acceptedIssuers
        }
        SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(both), null) }.socketFactory.also { factory = it }
    }

    private fun get(c: Context, url: String): JSONObject {
        val con = URL(url).openConnection() as HttpsURLConnection
        con.sslSocketFactory = ssl(c)
        con.setRequestProperty("User-Agent", AGENT)
        con.connectTimeout = 15000
        con.readTimeout = 15000
        try { return JSONObject(con.inputStream.bufferedReader().readText()) } finally { con.disconnect() }
    }

    /** Place name for "lat,lon" from OpenStreetMap, empty if there is no place */
    fun placeName(c: Context, pos: String): String {
        val (la, lo) = pos.split(",")
        val a = get(c, "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=13&accept-language=de&lat=$la&lon=$lo").optJSONObject("address") ?: return ""
        val n = listOf("city", "town", "village", "municipality", "county", "state").map { a.optString(it) }.firstOrNull { it.isNotEmpty() } ?: ""
        val land = if (a.optString("country_code") == "de") "" else a.optString("country")
        return listOf(n, land).filter { it.isNotEmpty() }.distinct().joinToString(", ")
    }

    fun search(c: Context, q: String): List<Place> {
        val r = get(c, "https://geocoding-api.open-meteo.com/v1/search?count=6&language=de&name=" + URLEncoder.encode(q, "UTF-8")).optJSONArray("results") ?: return emptyList()
        return (0 until r.length()).map { r.getJSONObject(it) }.map {
            Place(it.getString("name"), listOf(it.optString("admin1"), it.optString("country")).filter { s -> s.isNotEmpty() }.joinToString(", "), it.getDouble("latitude"), it.getDouble("longitude"))
        }
    }

    /** Temperature, WMO weather code, daytime */
    fun current(c: Context, source: String, lat: String, lon: String, own: Own? = null): Wx = when (source) {
        "own" -> own(c, own ?: throw IOException("Eigene Quelle ist nicht eingerichtet"), lat, lon)
        "dwd" -> {
            val j = get(c, "https://api.brightsky.dev/current_weather?lat=$lat&lon=$lon").getJSONObject("weather")
            val i = j.optString("icon")
            Wx(grad(j.getDouble("temperature")), code(i), !i.endsWith("night") && (i.endsWith("day") || daytime()))
        }
        "met" -> {
            val a = get(c, "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${short(lat)}&lon=${short(lon)}").getJSONObject("properties").getJSONArray("timeseries")
            val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            val now = System.currentTimeMillis()
            var e = a.getJSONObject(0)
            for (n in 1 until a.length()) { val x = a.getJSONObject(n); if (f.parse(x.getString("time"))!!.time > now) break; e = x }
            val d = e.getJSONObject("data")
            val s = d.optJSONObject("next_1_hours")?.getJSONObject("summary")?.getString("symbol_code") ?: ""
            Wx(grad(d.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")), code(s), !s.endsWith("night") && (s.endsWith("day") || daytime()))
        }
        else -> {
            val j = get(c, "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code,is_day").getJSONObject("current")
            Wx(grad(j.getDouble("temperature_2m")), j.getInt("weather_code"), j.getInt("is_day") == 1)
        }
    }

    private fun utc(pattern: String) = java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    private fun hourStart() = System.currentTimeMillis().let { it - it % 3_600_000 }
    private fun midnight() = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis

    /** Hours from now until midnight */
    fun rest(l: List<Hour>): List<Hour> { val a = hourStart(); val b = midnight(); return l.filter { it.at in a until b } }

    /** Chance of rain for an interval, the amount as a fallback */
    fun rain(l: List<Hour>): String {
        val p = l.maxOf { it.prob }; val mm = l.sumOf { if (it.mm > 0) it.mm else 0.0 }
        return if (p >= 0) "Regen $p %" else if (mm >= 0.1) String.format(java.util.Locale.GERMANY, "%.1f mm", mm) else ""
    }

    /** If a source lacks the chance of rain, it comes from Open-Meteo for those hours. */
    fun today(c: Context, source: String, lat: String, lon: String): List<Hour> {
        val l = hours(c, source, lat, lon)
        if (source == "openmeteo" || l.none { it.prob < 0 }) return l
        val m = try { hours(c, "openmeteo", lat, lon).associate { it.at to it.prob } } catch (e: Exception) { return l }
        return l.map { if (it.prob >= 0) it else Hour(it.at, it.temp, it.code, it.day, m[it.at] ?: -1, it.mm) }
    }

    private fun hours(c: Context, source: String, lat: String, lon: String): List<Hour> = rest(when (source) {
        "dwd" -> {
            val f = utc("yyyy-MM-dd'T'HH:mm:ss"); val q = utc("yyyy-MM-dd'T'HH:mm'Z'")
            val a = get(c, "https://api.brightsky.dev/weather?lat=$lat&lon=$lon&tz=UTC&date=${q.format(hourStart())}&last_date=${q.format(midnight())}").getJSONArray("weather")
            (0 until a.length()).map { a.getJSONObject(it) }.filter { !it.isNull("temperature") }.map {
                val i = it.optString("icon"); val t = f.parse(it.getString("timestamp").take(19))!!.time
                Hour(t, grad(it.getDouble("temperature")), code(i), !i.endsWith("night") && (i.endsWith("day") || daytime(t)), it.optInt("precipitation_probability", -1), it.optDouble("precipitation", -1.0))
            }
        }
        "met" -> {
            val f = utc("yyyy-MM-dd'T'HH:mm:ss'Z'")
            val a = get(c, "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${short(lat)}&lon=${short(lon)}").getJSONObject("properties").getJSONArray("timeseries")
            (0 until minOf(a.length(), 30)).map { a.getJSONObject(it) }.map {
                val d = it.getJSONObject("data"); val n = d.optJSONObject("next_1_hours"); val t = f.parse(it.getString("time"))!!.time
                val s = n?.getJSONObject("summary")?.getString("symbol_code") ?: ""
                Hour(t, grad(d.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")), code(s), !s.endsWith("night") && (s.endsWith("day") || daytime(t)),
                    -1, n?.optJSONObject("details")?.optDouble("precipitation_amount", -1.0) ?: -1.0)
            }
        }
        else -> {
            val h = get(c, "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&hourly=temperature_2m,weather_code,is_day,precipitation_probability&past_days=1&forecast_days=2&timeformat=unixtime").getJSONObject("hourly")
            val t = h.getJSONArray("time"); val g = h.getJSONArray("temperature_2m"); val w = h.getJSONArray("weather_code"); val d = h.getJSONArray("is_day"); val r = h.getJSONArray("precipitation_probability")
            (0 until t.length()).filter { !g.isNull(it) }.map { Hour(t.getLong(it) * 1000, grad(g.getDouble(it)), w.optInt(it, -1), d.optInt(it, 1) == 1, r.optInt(it, -1), -1.0) }
        }
    })

    /** Fetches a custom address. http is allowed so devices on the home network work too. */
    fun fetchOwn(c: Context, o: Own, lat: String, lon: String): Any {
        val u = URL(o.url.replace("{lat}", lat).replace("{lon}", lon))
        if (u.protocol != "http" && u.protocol != "https") throw IOException("Die Adresse muss mit http oder https beginnen")
        val con = u.openConnection() as HttpURLConnection
        if (con is HttpsURLConnection) con.sslSocketFactory = ssl(c)
        con.connectTimeout = 10000; con.readTimeout = 10000
        con.instanceFollowRedirects = o.header.isEmpty() // Do not pass the key on to other servers
        con.setRequestProperty("User-Agent", AGENT)
        if (o.header.isNotEmpty()) con.setRequestProperty(o.header, o.value)
        try {
            val code = try { con.responseCode } catch (e: UnknownHostException) { throw IOException("Der Server wurde nicht gefunden") } catch (e: IOException) { throw IOException("Der Server ist nicht erreichbar") }
            if (code == 401 || code == 403) throw IOException("Der Dienst lehnt den Zugang ab (Fehler $code). Stimmt der Schlüssel?")
            if (code != 200) throw IOException("Der Dienst antwortet mit Fehler $code")
            val out = ByteArrayOutputStream(); val b = ByteArray(16384)
            con.inputStream.use { while (true) { val n = it.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > 2_000_000) throw IOException("Die Antwort ist zu groß") } }
            val j = try { JSONTokener(out.toString("UTF-8")).nextValue() } catch (e: Exception) { null }
            if (j !is JSONObject && j !is JSONArray) throw IOException("Die Antwort ist kein JSON")
            return j
        } finally { con.disconnect() }
    }

    /** All single values of the response: path and value */
    fun fields(j: Any): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        fun walk(x: Any?, p: String) {
            if (out.size >= 400) return
            when (x) {
                is JSONObject -> x.keys().forEach { walk(x.opt(it), if (p.isEmpty()) it else "$p.$it") }
                is JSONArray -> for (i in 0 until minOf(x.length(), 3)) walk(x.opt(i), if (p.isEmpty()) "$i" else "$p.$i")
                null, JSONObject.NULL -> {}
                else -> out += p to x.toString().take(60)
            }
        }
        walk(j, "")
        return out
    }

    /** Possible temperature fields, only the most likely one, otherwise all candidates */
    fun tempFields(f: List<Pair<String, String>>): List<Pair<String, String>> {
        val num = f.filter { it.second.toDoubleOrNull() != null }
        for (names in listOf(setOf("temp", "temperature", "temperatur", "temp_c", "temperature_2m", "air_temperature"), null)) {
            val m = num.filter { val k = it.first.substringAfterLast(".").lowercase(); if (names != null) k in names else "temp" in k }
            if (m.isNotEmpty()) return m
        }
        return num
    }

    fun condField(f: List<Pair<String, String>>): String {
        for (p in listOf("weather.0.id", "state")) if (f.any { it.first == p }) return p
        for (k in listOf("weather_code", "weathercode", "condition.text", "symbol_code", "condition", "icon")) f.firstOrNull { it.first == k || it.first.endsWith(".$k") }?.let { return it.first }
        return ""
    }

    private fun pick(j: Any, path: String): String? {
        var x: Any? = j
        // Keys may contain dots themselves, so always take the longest match
        var rest = path
        while (rest.isNotEmpty()) {
            val o = x
            if (o is JSONArray) { x = rest.substringBefore(".").toIntOrNull()?.let { o.opt(it) }; rest = rest.substringAfter(".", "") }
            else if (o is JSONObject) {
                var k = rest
                while (!o.has(k)) { if ("." !in k) return null; k = k.substringBeforeLast(".") }
                x = o.opt(k); rest = rest.removePrefix(k).removePrefix(".")
            } else return null
        }
        return x?.takeIf { it != JSONObject.NULL && it !is JSONObject && it !is JSONArray }?.toString()
    }

    private fun own(c: Context, o: Own, lat: String, lon: String): Wx {
        val j = fetchOwn(c, o, lat, lon)
        val t = pick(j, o.temp)?.toDoubleOrNull() ?: throw IOException("Das Feld für die Temperatur enthält keine Zahl")
        if (t.isNaN() || t < -90 || t > 70) throw IOException("${grad(t)} ist keine Temperatur in °C")
        val s = (if (o.cond.isEmpty()) null else pick(j, o.cond)) ?: return Wx(grad(t), -1, daytime(), "")
        val n = s.toDoubleOrNull()?.toInt()
        if (n != null) return Wx(grad(t), if (n >= 200) owm(n) else n, daytime())
        val k = words(s.lowercase())
        // Translate known keywords, show free text from the source unchanged
        return Wx(grad(t), k, daytime() && "night" !in s, if (k >= 0 && s == s.lowercase() && " " !in s) null else s.take(40))
    }

    private fun owm(n: Int) = when (n) { in 200..299 -> 95; in 300..399 -> 51; 511 -> 66; 500, 520 -> 61; in 502..504 -> 65; in 500..599 -> 63; in 611..616 -> 68; 600 -> 71; in 600..699 -> 73; in 700..799 -> 45; 800 -> 0; 801, 802 -> 2; in 803..804 -> 3; else -> -1 }

    private fun words(s: String): Int = when {
        "lightning" in s || "gewitter" in s -> 95; "pouring" in s -> 65; "schneeregen" in s -> 68; "schnee" in s -> 73; "regen" in s || "drizzle" in s || "shower" in s -> 63
        "nebel" in s || "mist" in s -> 45; "partly" in s || "teil" in s || "leicht" in s && "wolk" in s -> 2; "sunny" in s || "sonn" in s || "klar" in s || "clear" in s -> 0
        "bedeckt" in s || "overcast" in s || "bewölkt" in s || "wolk" in s || "cloud" in s -> 3
        else -> code(s)
    }

    private fun grad(t: Double) = Math.round(t).toInt()
    private fun daytime(at: Long = System.currentTimeMillis()) = java.util.Calendar.getInstance().apply { timeInMillis = at }.get(java.util.Calendar.HOUR_OF_DAY) in 7..19
    // MET Norway requires at most four decimal places
    private fun short(s: String) = String.format(java.util.Locale.US, "%.3f", s.toDouble())

    /** Bright Sky and MET Norway symbol names to WMO codes, -1 = unknown */
    private fun code(s: String) = when {
        "thunder" in s -> 95; "sleet" in s -> 68; "hail" in s -> 68
        "snow" in s -> if ("light" in s) 71 else if ("heavy" in s) 75 else 73
        "rain" in s -> if ("light" in s) 61 else if ("heavy" in s) 65 else 63
        "fog" in s -> 45; s.startsWith("clear") -> 0; s.startsWith("fair") -> 1; s.startsWith("partly") -> 2; s.startsWith("cloudy") -> 3
        else -> -1
    }

    fun text(code: Int) = when (code) {
        0 -> "klar"; 1 -> "überwiegend klar"; 2 -> "leicht bewölkt"; 3 -> "bedeckt"
        45, 48 -> "Nebel"; 51, 53, 55 -> "Nieselregen"; 56, 57, 66, 67 -> "gefrierender Regen"
        61 -> "leichter Regen"; 63 -> "Regen"; 65 -> "starker Regen"
        68 -> "Schneeregen"
        71 -> "leichter Schneefall"; 73 -> "Schneefall"; 75 -> "starker Schneefall"; 77 -> "Schneegriesel"
        80, 81, 82 -> "Regenschauer"; 85, 86 -> "Schneeschauer"; 95, 96, 99 -> "Gewitter"; else -> ""
    }

    fun icon(code: Int, day: Boolean) = when (code) {
        0, 1 -> if (day) R.drawable.ic_w_sun else R.drawable.ic_w_moon
        2 -> if (day) R.drawable.ic_w_partly else R.drawable.ic_w_cloud
        45, 48 -> R.drawable.ic_w_fog
        in 51..68, in 80..82 -> R.drawable.ic_w_rain
        in 71..77, 85, 86 -> R.drawable.ic_w_snow
        in 95..99 -> R.drawable.ic_w_storm
        else -> R.drawable.ic_w_cloud
    }
}
