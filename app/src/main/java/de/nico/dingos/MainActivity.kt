package de.nico.dingos

import android.Manifest
import android.animation.*
import android.app.Activity
import android.app.Dialog
import android.content.*
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.net.wifi.WifiManager
import android.os.*
import android.provider.Settings
import android.text.InputType
import android.view.*
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

private const val INK = 0xFF2C2620.toInt()
private const val MUTED = 0xFF655640.toInt()
private const val CARD = 0xFFF8F0E2.toInt()
private const val LINE = 0xFFD0BFA2.toInt()
private const val FILL = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class MainActivity : Activity() {
    private enum class V { SLIDE, ALBUM, SEND, SET, DAY, NIGHT }

    private val ui = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    private val net = Executors.newSingleThreadExecutor()
    private val dates = Executors.newSingleThreadExecutor()
    private lateinit var p: SharedPreferences

    // Settings
    private var random = true // Shuffle photos or show them by album and file name
    private var secs = 15; private var trans = "weich"; private var clock = true; private var weather = true
    private var night = true; private var bri = 4; private var clean = false; private var stamp = true; private var album = "alle"
    private var favs = HashSet<String>()
    private var nFrom = 22 * 60; private var nTo = 7 * 60; private var nClock = true // Night mode in minutes since midnight

    // Slideshow
    private var scan = Scan(emptyList(), 0)
    private var play = ArrayList<String>(); private var idx = 0
    private var paused = false; private var view = V.SLIDE; private var active = false
    private var ready: Pair<String, Pic>? = null
    private var shown: String? = null; private var job = 0; private var fails = 0
    private var fade: Animator? = null
    private var touched = 0L; private var awakeUntil = 0L
    private var wx: Wx? = null; private var wxAt = 0L; private var wxTry = 0L
    private var lastText = ""; private var timeOk = clockSet()
    private var server: UploadServer? = null
    private var auto = false; private var fresh: Release? = null; private var loaded = false // Automatic updates, newer version, its file is checked and ready
    private var updAt = 0L; private var updBusy = false; private var dark = false // Next automatic check, night right now
    private var welcomeAt = 0L // First time the welcome screen had the focus
    private var today = 0 // Current day as yyyymmdd, 0 while the clock is not set
    private var lastDay = 0 // Last day the clock was right before this start
    private var xmasAt = 0L // Start of the Christmas welcome

    // Views
    private lateinit var root: FrameLayout; private lateinit var photoBox: FrameLayout
    private lateinit var front: PhotoView; private lateinit var back: PhotoView
    private lateinit var side: FrameLayout; private lateinit var dial: View; private lateinit var rule: View; private lateinit var empty: TextView
    private lateinit var time: TextView; private lateinit var date: TextView; private lateinit var wxRow: LinearLayout
    private lateinit var credits: View; private lateinit var place: TextView; private lateinit var taken: TextView; private val captions = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String?>>()
    private lateinit var wxIcon: ImageView; private lateinit var wxText: TextView
    private lateinit var menu: LinearLayout; private lateinit var pauseIcon: ImageView; private lateinit var pauseText: TextView; private lateinit var favIcon: ImageView
    private lateinit var panel: FrameLayout; private lateinit var nightView: LinearLayout; private lateinit var nDial: View; private lateinit var nTime: TextView; private lateinit var nDate: TextView
    private lateinit var toast: TextView; private lateinit var hello: TextView; private lateinit var memory: TextView; private var welcome: FrameLayout? = null
    private lateinit var stampBox: FrameLayout; private lateinit var stampText: View; private lateinit var stampPlace: TextView; private lateinit var stampDate: TextView
    private var sendState: TextView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        p = getSharedPreferences("settings", MODE_PRIVATE)
        // Before favs and turns are loaded, so they already see the new paths
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) moveFolder()
        random = p.getBoolean("random", true)
        secs = p.getInt("secs", 15); trans = p.getString("trans", "weich")!!; clock = p.getBoolean("clock", true); weather = p.getBoolean("weather", true)
        night = p.getBoolean("night", true); bri = p.getInt("bri", 4); clean = p.getBoolean("clean", false); stamp = p.getBoolean("stamp", true); album = p.getString("album", "alle")!!
        nFrom = p.getInt("nFrom", nFrom); nTo = p.getInt("nTo", nTo); nClock = p.getBoolean("nClock", true); auto = p.getBoolean("auto", false)
        favs = HashSet(p.getStringSet("favs", emptySet())!!)
        turns.all.forEach { (k, v) -> if (v is Int) Photos.extra[k] = v }
        updAt = SystemClock.elapsedRealtime() + 120_000; Update.tell = { say(it) }
        if (b == null) disk.execute { Update.tidy(applicationContext) }
        build()
        lastDay = p.getInt("lastDay", 0)
        if (b == null) buildWelcome()
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 1)
        else disk.execute { Photos.prepareFolder(applicationContext) }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        if (res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) { moveFolder(); disk.execute { Photos.prepareFolder(applicationContext) }; rescan() }
    }

    /** Moves the old photo folder and rewrites stored paths (favorites, rotations) to match. Idempotent. */
    private fun moveFolder() {
        Photos.migrate(applicationContext)
        val oldDir = File(Photos.storage, "Bilderrahmen")
        if (oldDir.exists()) return
        val oldP = oldDir.path + "/"
        val newP = Photos.root.path + "/"
        fun fixed(s: String) = if (s.startsWith(oldP)) newP + s.removePrefix(oldP) else s
        val stored = p.getStringSet("favs", emptySet())!!
        val newStored = HashSet(stored.map { fixed(it) })
        if (newStored != stored) p.edit().putStringSet("favs", newStored).apply()
        favs = HashSet(favs.map { fixed(it) })
        val te = turns.edit(); var turnsChanged = false
        turns.all.forEach { (k, v) -> if (v is Int && k.startsWith(oldP)) { te.remove(k).putInt(fixed(k), v); turnsChanged = true } }
        if (turnsChanged) te.apply()
        val moved = Photos.extra.filterKeys { it.startsWith(oldP) }
        for ((k, v) in moved) { Photos.extra.remove(k); Photos.extra[fixed(k)] = v }
    }

    override fun onResume() {
        super.onResume()
        active = true
        touched = SystemClock.elapsedRealtime()
        tick.run(); poll.run(); restart()
        if (view == V.SET) openSettings()
        if (view == V.SEND) setView(V.SLIDE)
    }

    override fun onPause() {
        active = false
        ui.removeCallbacksAndMessages(null)
        stopServer()
        super.onPause()
    }

    override fun onDestroy() { Update.tell = null; disk.shutdown(); net.shutdown(); dates.shutdown(); thumbJobs.shutdown(); super.onDestroy() }

    override fun onWindowFocusChanged(f: Boolean) { if (f) { hideBars(); if (welcomeAt == 0L) welcomeAt = SystemClock.elapsedRealtime() } }
    private fun hideBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onUserInteraction() { touched = SystemClock.elapsedRealtime(); if (loaded) { ui.removeCallbacks(offer); ui.postDelayed(offer, 3000) } }
    @Deprecated("") override fun onBackPressed() { if (view == V.ALBUM && inAlbum != null) openAlbums() else if (view != V.SLIDE) setView(V.SLIDE) else menu(false) }

    // ---------- Building blocks ----------
    private val serif by lazy { Typeface.createFromAsset(assets, "fonts/serif.ttf") }
    private val mono by lazy { Typeface.createFromAsset(assets, "fonts/mono.ttf") }
    private fun text(s: String, size: Float, color: Int, font: Typeface = serif) = TextView(this).apply {
        text = s; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size); setTextColor(color); typeface = font
    }
    private fun round(color: Int, r: Float, stroke: Int = 0): Drawable {
        val g = GradientDrawable().apply { setColor(color); cornerRadius = r; if (stroke != 0) setStroke(1, stroke) }
        return RippleDrawable(ColorStateList.valueOf(0x22000000), g, if (color == 0) ColorDrawable(Color.WHITE) else null)
    }
    private fun icon(res: Int, tint: Int) = ImageView(this).apply { setImageResource(res); imageTintList = ColorStateList.valueOf(tint) }
    private fun box(horizontal: Boolean, grav: Int = Gravity.CENTER_VERTICAL) = LinearLayout(this).apply { orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; gravity = grav }
    private fun frame(w: Int, h: Int, g: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = FrameLayout.LayoutParams(w, h, g).apply { setMargins(l, t, r, b) }
    private fun lin(w: Int, h: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = LinearLayout.LayoutParams(w, h).apply { setMargins(l, t, r, b) }
    private fun pill(s: String, on: Boolean = false, click: () -> Unit) = text(s, 17f, if (on) PAPER else INK, mono).apply {
        gravity = Gravity.CENTER; minWidth = 84; setPadding(18, 0, 18, 0); background = round(if (on) INK else CARD, 2f, if (on) INK else LINE); setOnClickListener { click() }
    }

    /** Plain analog clock */
    private inner class Dial(val ink: Int) : View(this) {
        private val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeCap = Paint.Cap.ROUND }
        override fun onDraw(c: Canvas) {
            val m = width / 2f; val r = m - 2; val k = Calendar.getInstance(); val min = k.get(Calendar.MINUTE)
            q.style = Paint.Style.STROKE; q.strokeWidth = 1.5f; c.drawCircle(m, m, r, q)
            fun line(deg: Float, a: Float, b: Float, w: Float) { q.strokeWidth = w; c.save(); c.rotate(deg, m, m); c.drawLine(m, m - r * a, m, m - r * b, q); c.restore() }
            for (i in 0..3) line(i * 90f, 0.86f, 0.95f, 1.5f)
            line((k.get(Calendar.HOUR) + min / 60f) * 30, 0f, 0.5f, 3.5f); line(min * 6f, 0f, 0.75f, 2f)
            q.style = Paint.Style.FILL; c.drawCircle(m, m, 4f, q)
        }
    }

    // ---------- Layout ----------
    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(PAPER) }
        photoBox = FrameLayout(this)
        back = PhotoView(this).apply { alpha = 0f }; front = PhotoView(this).apply { alpha = 0f }
        photoBox.addView(back, FILL, FILL); photoBox.addView(front, FILL, FILL)
        root.addView(photoBox, FILL, FILL)
        empty = text("", 32f, INK).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.2f); visibility = View.GONE }
        root.addView(empty, frame(W - SIDE - 96, WRAP, Gravity.CENTER_VERTICAL, l = 48))

        // Side panel: clock, date and weather in the middle, photo details fixed at the bottom
        side = FrameLayout(this).apply { setBackgroundColor(PAPER) }
        val c = box(false, Gravity.CENTER)
        dial = Dial(INK); time = text("", 28f, MUTED, mono).apply { letterSpacing = 0.12f }
        rule = View(this).apply { setBackgroundColor(MUTED) }
        date = text("", 46f, INK).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 0.95f) }
        wxRow = box(true, Gravity.CENTER); wxIcon = icon(R.drawable.ic_w_cloud, MUTED); wxText = text("", 20f, MUTED, mono).apply { maxLines = 2 }
        wxRow.addView(wxIcon, 32, 32); wxRow.addView(wxText, lin(WRAP, WRAP, l = 12))
        c.addView(dial, 132, 132); c.addView(time, lin(WRAP, WRAP, t = 20)); c.addView(rule, lin(40, 1, t = 24, b = 20)); c.addView(date); c.addView(wxRow, lin(WRAP, WRAP, t = 22))
        side.addView(c, frame(FILL, FILL, Gravity.CENTER, l = 20, r = 20))
        hello = text("", 22f, MUTED).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        side.addView(hello, frame(FILL, WRAP, Gravity.TOP, l = 20, t = 44, r = 20))
        val f = box(false, Gravity.CENTER)
        memory = text("", 28f, INK).apply { gravity = Gravity.CENTER; visibility = View.GONE }; f.addView(memory)
        place = text("", 28f, INK).apply { gravity = Gravity.CENTER; maxLines = 2 }; taken = text("", 17f, MUTED, mono)
        f.addView(place); f.addView(taken, lin(WRAP, WRAP, t = 4))
        credits = f; side.addView(f, frame(FILL, WRAP, Gravity.BOTTOM, l = 20, r = 20, b = 44))
        root.addView(side, frame(SIDE, FILL, Gravity.END))

        // Capture place and date on the photo itself, fades in as the panel slides out
        val cream = 0xFFF8F0E2.toInt(); val st = box(false, Gravity.START).apply { setPadding(28, 72, 28, 30); visibility = View.GONE
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x99000000.toInt(), 0x4D000000, 0)) } // Soft shade, keeps the text readable on bright photos
        fun line(size: Float, font: Typeface) = text("", size, cream, font).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(8f, 0f, 1f, 0xCC000000.toInt()); setPadding(12, 0, 12, 0) }
        stampPlace = line(32f, serif); stampDate = line(20f, mono)
        st.addView(stampPlace); st.addView(stampDate, lin(WRAP, WRAP, t = 4))
        stampText = st; stampBox = FrameLayout(this).apply { addView(st, frame(FILL, WRAP, Gravity.BOTTOM)) }
        root.addView(stampBox, FILL, FILL)

        val touch = View(this)
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (menu.visibility == View.VISIBLE) menu(false) else if (onWeather(e)) setView(V.DAY) else if (!clean && e.x > W - SIDE) menu(true) else togglePanel()
                return true
            }
            override fun onLongPress(e: MotionEvent) = menu(true)
            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = b.x - (a?.x ?: b.x); val dy = b.y - (a?.y ?: b.y)
                if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy)) step(if (dx < 0) 1 else -1)
                return true
            }
        })
        touch.setOnTouchListener { _, e -> gd.onTouchEvent(e) }
        root.addView(touch, FILL, FILL)

        menu = box(true, Gravity.CENTER).apply { setBackgroundColor(PAPER); visibility = View.GONE; isClickable = true }
        fun mb(res: Int, label: String, click: () -> Unit): Pair<ImageView, TextView> {
            val i = icon(res, INK); val t = text(label, 14f, MUTED, mono)
            menu.addView(box(false, Gravity.CENTER).apply { addView(i, 36, 36); addView(t, lin(WRAP, WRAP, t = 8)); background = round(0, 0f); setOnClickListener { click(); if (view == V.SLIDE) menu(true) } }, lin(112, FILL))
            return i to t
        }
        mb(R.drawable.ic_back, "Zurück") { step(-1) }
        mb(R.drawable.ic_pause, "Pause") { paused = !paused; syncMenu(); restart() }.let { pauseIcon = it.first; pauseText = it.second }
        mb(R.drawable.ic_next, "Weiter") { step(1) }
        favIcon = mb(R.drawable.ic_heart, "Favorit") { toggleFav() }.first
        mb(R.drawable.ic_rotate, "Drehen") { play.getOrNull(idx)?.let { rotate(listOf(it)) {} } }
        mb(R.drawable.ic_album, "Alben") { setView(V.ALBUM) }
        mb(R.drawable.ic_phone, "Senden") { setView(V.SEND) }
        mb(R.drawable.ic_sliders, "Einstellungen") { setView(V.SET) }
        root.addView(menu, frame((if (clean) W else W - SIDE), 124, Gravity.BOTTOM or Gravity.START))

        panel = FrameLayout(this).apply { setBackgroundColor(PAPER); visibility = View.GONE; isClickable = true }
        root.addView(panel, FILL, FILL)
        nightView = box(false, Gravity.CENTER).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE
            setOnClickListener { awakeUntil = SystemClock.elapsedRealtime() + 180_000; setView(V.SLIDE) } }
        nDial = Dial(0xFF6B6050.toInt()); nTime = text("", 30f, 0xFF5C5244.toInt(), mono).apply { letterSpacing = 0.12f }; nDate = text("", 38f, 0xFF5C5244.toInt())
        nightView.addView(nDial, lin(260, 260)); nightView.addView(nTime, lin(WRAP, WRAP, t = 32)); nightView.addView(nDate, lin(WRAP, WRAP, t = 8))
        root.addView(nightView, FILL, FILL)
        toast = text("", 18f, PAPER, mono).apply { setBackgroundColor(INK); setPadding(28, 16, 28, 16); alpha = 0f }
        root.addView(toast, frame(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL, t = 40))
        setContentView(root)
        slide(if (clean) 1f else 0f); showInfo(); applyBrightness()
    }

    private fun save() = p.edit().putInt("secs", secs).putBoolean("random", random).putString("trans", trans).putBoolean("clock", clock).putBoolean("weather", weather).putBoolean("night", night).putInt("nFrom", nFrom).putInt("nTo", nTo).putBoolean("nClock", nClock)
        .putInt("bri", bri).putBoolean("clean", clean).putBoolean("stamp", stamp).putBoolean("auto", auto).putString("album", album).putStringSet("favs", HashSet(favs)).apply()

    private fun say(s: String) { toast.text = s; toast.animate().cancel(); toast.animate().alpha(1f).setDuration(200).start(); ui.removeCallbacks(hush); ui.postDelayed(hush, 2500) }
    private val hush = Runnable { toast.animate().alpha(0f).setDuration(300).start() }

    private fun showInfo() {
        for (v in listOf(dial, time, date, rule)) v.visibility = if (clock && timeOk) View.VISIBLE else View.GONE
        wxRow.visibility = if (weather && wx != null) View.VISIBLE else View.GONE
        stampBox.visibility = if (stamp) View.VISIBLE else View.GONE
        val h = salute(); if (h != hello.text.toString()) hello.text = h
    }

    // ---------- Personal touches ----------
    private fun greeting() = p.getString("greeting", null) ?: "Hallo,"

    /** "Hallo Anna und Ben," -> "Anna und Ben". Empty if the greeting does not start with a known salutation. */
    private fun names(): String {
        val m = Regex("^(Hallo|Hi|Hey|Moin|Servus|Guten Tag|Liebe[rs]?)\\b[ ,]*", RegexOption.IGNORE_CASE).find(greeting()) ?: return ""
        return greeting().substring(m.range.last + 1).trim(' ', ',', '!', '.')
    }

    /** Small line at the top of the panel: holidays all day, otherwise a good morning for three hours after night mode ends */
    private fun salute(): String {
        if (!timeOk) return ""
        val c = Calendar.getInstance(); val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val start = if (night) nTo else 7 * 60
        val s = when ((c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)) {
            1224, 1225, 1226 -> "Frohe Weihnachten"
            1231 -> "Guten Rutsch"
            101 -> "Frohes neues Jahr"
            else -> if (start < 12 * 60 && m in start until start + 180) "Guten Morgen" else return ""
        }
        val n = names(); return if (n.isEmpty()) s else "$s, $n"
    }

    /** Greeting on the full screen after power-on, covers the time until photo and clock are ready */
    private fun buildWelcome() {
        val c = box(false, Gravity.CENTER).apply { setPadding(80, 0, 80, 0) }
        val t = text(greeting().trimEnd(' ', ','), 92f, INK).apply { gravity = Gravity.CENTER; maxLines = 3 }
        val l = View(this).apply { setBackgroundColor(MUTED) }
        c.addView(t); c.addView(l, lin(64, 1, t = 32))
        for (v in listOf(t, l)) { v.alpha = 0f; v.animate().alpha(1f).setStartDelay(300).setDuration(1600).start() }
        val w = FrameLayout(this).apply { setBackgroundColor(PAPER); setOnClickListener { endWelcome() } }
        w.addView(c, FILL, FILL); root.addView(w, FILL, FILL); welcome = w
    }

    private fun christmas(d: Int) = d % 10000 in 1224..1226

    /**
     * From December 24 to 26 a snowy Christmas scene replaces the greeting. The clock is not set right after power-on,
     * so until then the last known day decides: shortly before or during Christmas the scene starts right away.
     */
    private fun wantsChristmas() = if (today != 0) christmas(today) else lastDay % 10000 in 1220..1226

    private fun startChristmas(w: FrameLayout) {
        xmasAt = SystemClock.elapsedRealtime()
        val s = FrameLayout(this).apply { alpha = 0f }; s.addView(Snow(this), FILL, FILL)
        val cream = 0xFFF8F0E2.toInt(); val n = names()
        val c = box(false, Gravity.CENTER).apply { setPadding(80, 0, 80, 110) }
        fun line(t: String, size: Float) = text(t, size, cream).apply { gravity = Gravity.CENTER; maxLines = 2; setShadowLayer(14f, 0f, 2f, 0x99000000.toInt()) }
        c.addView(line(if (n.isEmpty()) "Schöne Weihnachten" else "Schöne Weihnachten,", 96f))
        if (n.isNotEmpty()) c.addView(line(n, 72f), lin(WRAP, WRAP, t = 8))
        s.addView(c, FILL, FILL); w.addView(s, FILL, FILL)
        if (welcomeAt == 0L) { // Nothing was visible yet, so skip the normal greeting
            w.removeViewAt(0); s.alpha = 1f; c.alpha = 0f
            c.animate().alpha(1f).setStartDelay(300).setDuration(1600).start()
        } else {
            w.getChildAt(0).animate().alpha(0f).setDuration(600).start()
            s.animate().alpha(1f).setStartDelay(500).setDuration(1800).start()
        }
    }
    private fun endWelcome() { val w = welcome ?: return; welcome = null; w.isClickable = false; w.animate().alpha(0f).setDuration(1500).withEndAction { root.removeView(w) }.start() }

    // Capture days as yyyymmdd, 0 without a reliable date
    private val days = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private var indexed = false; private var indexing = false

    /** Reads the capture days of new photos in the background */
    private fun index(files: List<String>) {
        if (indexing) return
        val todo = files.filter { !days.containsKey(it) }
        if (todo.isEmpty() && indexed) return
        indexing = true
        dates.execute {
            todo.forEach { days[it] = Photos.day(it) }
            ui.post { indexing = false; if (!indexed) { indexed = true; favorToday() } }
        }
    }

    /** Puts photos from the same day of earlier years first, then those from the same month */
    private fun sorted(l: List<String>): List<String> = if (today == 0) l else l.sortedBy {
        val d = days[it] ?: 0
        if (d == 0 || d / 10000 >= today / 10000) 2 else if (d % 10000 == today % 10000) 0 else if (d / 100 % 100 == today / 100 % 100) 1 else 2
    }

    /** Applies the preference to the rest of the current round */
    private fun favorToday() {
        if (!random || play.size < idx + 3) return
        val rest = play.drop(idx + 1); val s = sorted(rest)
        if (s == rest) return
        play = ArrayList(play.take(idx + 1) + s); dropReady(); preload()
    }

    private fun memoryText(path: String): String {
        val d = days[path] ?: 0; val n = today / 10000 - d / 10000
        return if (today == 0 || d == 0 || n < 1 || d % 10000 != today % 10000) "" else if (n == 1) "Heute vor einem Jahr" else "Heute vor $n Jahren"
    }

    /** Panel and photo move together: 0 = panel visible, 1 = photo fills the screen */
    private var open = 0f; private var sliding: Animator? = null
    private fun slide(x: Float) { open = x; side.translationX = SIDE * x; front.open = x; back.open = x; stampBox.alpha = x }
    private fun togglePanel() {
        clean = !clean; save(); sliding?.cancel()
        sliding = ValueAnimator.ofFloat(open, if (clean) 1f else 0f).apply {
            duration = 700; interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.1f, 1f)
            addUpdateListener { slide(it.animatedValue as Float) }; start()
        }
    }

    private fun menu(on: Boolean) {
        ui.removeCallbacks(menuOff)
        if (on) { syncMenu(); menu.layoutParams = frame((if (clean) W else W - SIDE), 124, Gravity.BOTTOM or Gravity.START)
            if (menu.visibility != View.VISIBLE) { menu.alpha = 0f; menu.visibility = View.VISIBLE }; menu.animate().alpha(1f).setDuration(250).start(); ui.postDelayed(menuOff, 6000) }
        else menuOff.run()
    }
    private val menuOff = Runnable { menu.animate().cancel(); menu.visibility = View.GONE }
    private fun syncMenu() {
        pauseIcon.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause); pauseText.text = if (paused) "Start" else "Pause"
        favIcon.setImageResource(if (shown in favs) R.drawable.ic_heart_f else R.drawable.ic_heart)
    }
    private fun toggleFav() {
        val s = shown ?: return
        if (!favs.remove(s)) { favs.add(s); say("Als Favorit markiert") } else say("Favorit entfernt")
        save(); syncMenu(); rescan()
    }

    private val turns by lazy { getSharedPreferences("rotation", MODE_PRIVATE) }
    private fun saveTurns() = turns.edit().clear().apply { Photos.extra.forEach { (k, v) -> if (v != 0) putInt(k, v) } }.apply()
    private var quick = false
    private fun rotate(sel: List<String>, then: () -> Unit) {
        disk.execute {
            sel.forEach { Photos.rotate(applicationContext, it) }
            ui.post {
                saveTurns(); sel.forEach { thumbs.remove("$it|190"); thumbs.remove("$it|253") }
                if (ready?.first in sel) dropReady()
                if (play.getOrNull(idx) in sel) { quick = true; show() }
                then()
            }
        }
    }

    // ---------- Tick ----------
    private val tick: Runnable = object : Runnable {
        override fun run() {
            val d = Date(); val now = SystemClock.elapsedRealtime()
            // Without a valid time HTTPS fails too, so fetch the weather as soon as the clock is set
            if (clockSet() != timeOk) { timeOk = !timeOk; showInfo(); if (timeOk && wx == null) wxTry = now - 60_001 }
            val c = Calendar.getInstance()
            val day = if (timeOk) c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH) else 0
            if (day != today) { today = day; if (day != 0) p.edit().putInt("lastDay", day).apply(); favorToday(); shown?.let { caption(it) } }
            // Welcome screen: at least 6 seconds, at most 20 if the clock or the first photo takes longer. Christmas gets 16 seconds.
            welcome?.let { if (xmasAt == 0L && wantsChristmas()) startChristmas(it) }
            if (xmasAt > 0) { val w = now - maxOf(xmasAt, welcomeAt); if (welcomeAt > 0 && (w > 16_000 || (w > 6_000 && today != 0 && !christmas(today)))) endWelcome() }
            else if (welcome != null && welcomeAt > 0) { val w = now - welcomeAt; if (w > 20_000 || (w > 6_000 && timeOk && (shown != null || empty.visibility == View.VISIBLE))) endWelcome() }
            val t = SimpleDateFormat("HH:mm", Locale.GERMANY).format(d)
            if (t != lastText) { lastText = t; val s = SimpleDateFormat("EEEE, d. MMMM", Locale.GERMANY).format(d); time.text = t; date.text = s.replace(", ", ",\n"); dial.invalidate(); nDial.invalidate(); nTime.text = t; nDate.text = s; showInfo() }
            val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
            dark = night && timeOk && if (nFrom <= nTo) m in nFrom until nTo else m >= nFrom || m < nTo
            if (view == V.SLIDE && dark && now > awakeUntil && now - touched > 30_000) setView(V.NIGHT)
            if (view == V.NIGHT && !dark) setView(V.SLIDE)
            if (view == V.ALBUM || view == V.SET || view == V.DAY) { if (now - touched > 180_000) setView(V.SLIDE) }
            if (view == V.SEND && now - touched > 900_000) setView(V.SLIDE)
            if (wx != null && now - wxAt > 3 * 3_600_000L) { wx = null; showInfo() }
            if (weather && now - wxTry > (if (wx == null) 60_000 else 1_800_000)) loadWeather()
            if (auto && timeOk && now > updAt && !updBusy && wifi() != null) autoUpdate()
            ui.removeCallbacks(this); ui.postDelayed(this, 1000)
        }
    }
    private val poll: Runnable = object : Runnable { override fun run() { rescan(); ui.removeCallbacks(this); ui.postDelayed(this, 15_000) } }

    private fun own(): Own? = p.getString("ownUrl", null)?.let { Own(p.getString("ownName", "")!!, it, p.getString("ownHeader", "")!!, p.getString("ownValue", "")!!, p.getString("ownTemp", "")!!, p.getString("ownCond", "")!!) }
    private fun source(): Source { val k = p.getString("source", null); val o = own(); return if (k == "own" && o != null) Source("own", o.name, "") else Weather.source(k) }

    private fun showWeather(r: Wx) { wx = r; wxAt = SystemClock.elapsedRealtime(); wxTry = wxAt; wxIcon.setImageResource(Weather.icon(r.code, r.day)); wxText.text = r.text; showInfo() }

    // ---------- Capture location: each area is looked up only once ----------
    private val places by lazy { getSharedPreferences("places", MODE_PRIVATE) }
    private val asked = HashMap<String, Long>()
    private fun caption(path: String) {
        val c = captions[path]
        val a = c?.second?.let { places.getString(it, "") } ?: ""; val b = c?.first ?: ""; val h = memoryText(path)
        if (a == place.text.toString() && b == taken.text.toString() && h == memory.text.toString()) return
        val set = Runnable { memory.text = h; memory.visibility = if (h.isEmpty()) View.GONE else View.VISIBLE; place.text = a; taken.text = b; place.visibility = if (a.isEmpty()) View.GONE else View.VISIBLE; stampPlace.text = a; stampDate.text = b; stampPlace.visibility = place.visibility; stampText.visibility = if (a.isEmpty() && b.isEmpty()) View.GONE else View.VISIBLE
            for (v in listOf(credits, stampText)) v.animate().alpha(1f).setDuration(500).start() }
        credits.animate().cancel(); stampText.animate().cancel()
        if (place.text.isEmpty() && taken.text.isEmpty() && memory.text.isEmpty()) { credits.alpha = 0f; stampText.alpha = 0f; set.run() } else { stampText.animate().alpha(0f).setDuration(400).start(); credits.animate().alpha(0f).setDuration(400).withEndAction(set).start() }
    }
    private fun findPlace(pos: String) {
        val now = SystemClock.elapsedRealtime()
        if (places.contains(pos) || now - (asked[pos] ?: -600_000L) < 600_000 || wifi() == null) return
        asked[pos] = now
        net.execute {
            try {
                val n = Weather.placeName(applicationContext, pos)
                places.edit().putString(pos, n).apply()
                ui.post { shown?.let { if (captions[it]?.second == pos) { caption(it); showInfo() } } }
            } catch (e: Exception) { android.util.Log.w("dingos", "Aufnahmeort: $e") }
            try { Thread.sleep(1100) } catch (e: InterruptedException) { } // at most one request per second
        }
    }

    private fun loadWeather(tell: Boolean = false) {
        wxTry = SystemClock.elapsedRealtime()
        val src = source(); val mine = own()
        val la = p.getString("lat", null) ?: if (src.key == "own") "" else return; val lo = p.getString("lon", null) ?: ""
        net.execute {
            try {
                val r = Weather.current(applicationContext, src.key, la, lo, mine)
                ui.post { if (src.key != source().key || mine?.url != own()?.url) return@post
                    if (tell) say("${src.name}: ${r.temp} °C"); showWeather(r) }
            } catch (e: Exception) { android.util.Log.w("dingos", "Wetter: $e"); if (tell) ui.post { say(if (src.key == "own" && e.message != null) e.message!! else if (e is java.io.FileNotFoundException) "${src.name} hat für diesen Ort keine Daten" else "${src.name} ist nicht erreichbar") } }
        }
    }

    // ---------- Forecast for today ----------
    private var day: List<Hour> = emptyList(); private var dayKey = ""; private var dayAt = 0L

    /** Does the tap hit the weather line in the panel? With some margin so it is easy to hit. */
    private fun onWeather(e: MotionEvent): Boolean {
        if (clean || wxRow.visibility != View.VISIBLE) return false
        val at = IntArray(2); wxRow.getLocationOnScreen(at)
        return e.rawX > W - SIDE && e.rawY > at[1] - 24 && e.rawY < at[1] + wxRow.height + 24
    }

    private fun openDay() {
        val la = p.getString("lat", null); val lo = p.getString("lon", null)
        if (la == null || lo == null) { page("Heute", "Für die Vorhersage bitte in den Einstellungen den Ort für das Wetter wählen."); return }
        // Custom sources only provide the current value, the hours then come from Open-Meteo
        val src = if (source().key == "own") Weather.source(null) else source()
        val key = "${src.key}|$la|$lo"
        if (day.isNotEmpty() && key == dayKey && SystemClock.elapsedRealtime() - dayAt < 600_000) { showDay(src); return }
        page("Heute", "").addView(text("Vorhersage wird geladen", 32f, MUTED), frame(WRAP, WRAP, Gravity.CENTER))
        net.execute {
            val r = try { Weather.today(applicationContext, src.key, la, lo) } catch (e: Exception) { android.util.Log.w("dingos", "Vorhersage: $e"); emptyList<Hour>() }
            ui.post {
                if (r.isNotEmpty()) { day = r; dayKey = key; dayAt = SystemClock.elapsedRealtime() }
                if (view != V.DAY) return@post
                if (r.isNotEmpty()) showDay(src)
                else page("Heute", "").addView(text("Die Vorhersage ist gerade nicht erreichbar.", 32f, INK), frame(WRAP, WRAP, Gravity.CENTER))
            }
        }
    }

    private fun showDay(src: Source) {
        // The current hour shows the same value as the panel
        val list = Weather.rest(day).mapIndexed { i, h -> wx?.takeIf { i == 0 && it.code >= 0 }?.let { Hour(h.at, it.temp, it.code, it.day, h.prob, h.mm) } ?: h }
        if (list.isEmpty()) { day = emptyList(); openDay(); return }
        val lo = list.minOf { it.temp }; val hi = list.maxOf { it.temp }
        val sub = listOf(p.getString("city", "") ?: "", (if (lo == hi) "$lo °C" else "$lo bis $hi °C") + " bis Mitternacht",
            if (source().key == "own") "Vorhersage von ${src.name}" else "").filter { it.isNotEmpty() }.joinToString("\n")
        val left = page("Heute", sub)
        val rows = box(false, Gravity.CENTER_VERTICAL)
        // At most eight rows. With larger steps the heaviest rain of the interval counts.
        val f = SimpleDateFormat("HH:mm", Locale.GERMANY)
        list.chunked((list.size + 7) / 8).forEachIndexed { i, part ->
            val h = part[0]
            if (i > 0) rows.addView(View(this).apply { setBackgroundColor(LINE) }, lin(FILL, 1))
            val l = box(true)
            l.addView(text(if (i == 0) "Jetzt" else f.format(Date(h.at)), 20f, MUTED, mono), lin(110, WRAP))
            l.addView(icon(Weather.icon(h.code, h.day), INK), 40, 40)
            l.addView(text(Weather.text(h.code), 28f, INK), LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = 24 })
            l.addView(text(Weather.rain(part), 18f, MUTED, mono).apply { gravity = Gravity.END }, lin(170, WRAP))
            l.addView(text("${h.temp} °C", 26f, INK, mono).apply { gravity = Gravity.END }, lin(130, WRAP))
            rows.addView(l, lin(FILL, 88))
        }
        left.addView(rows, frame(FILL, FILL, Gravity.TOP, l = 48, r = 48))
    }

    // ---------- Slideshow ----------
    private fun rescan(then: (() -> Unit)? = null) {
        val f = HashSet(favs)
        disk.execute { val s = Photos.scan(f); ui.post { if (active) { applyScan(s); then?.invoke() } } }
    }

    private fun applyScan(s: Scan) {
        scan = s; index(s.albums.first().files)
        val files = (s.albums.firstOrNull { it.key == album } ?: s.albums.first()).files
        val set = HashSet(files); val have = HashSet(play)
        val cur = play.getOrNull(idx)
        if (play.isEmpty()) { play = ArrayList(if (random) sorted(files.shuffled()) else files); idx = 0 }
        else {
            val fresh = files.filter { it !in have }.shuffled()
            if (fresh.isEmpty() && play.all { it in set }) return
            idx = play.take(idx + 1).count { it in set } - 1
            play = ArrayList(play.filter { it in set }); play.addAll((idx + 1).coerceIn(0, play.size), fresh); idx = idx.coerceAtLeast(0)
            if (!random) { val at = play.getOrNull(idx); play = ArrayList(files); idx = files.indexOf(at).coerceAtLeast(0) }
            if (ready?.first !in set || fresh.isNotEmpty()) dropReady()
        }
        fails = 0
        empty.visibility = if (play.isEmpty()) View.VISIBLE else View.GONE
        if (play.isEmpty()) {
            empty.text = "Noch keine Fotos\n\nAm PC: Fotos in den Ordner \u201EDingOS\u201C kopieren.\nVom Handy: Bildschirm gedrückt halten und \u201ESenden\u201C antippen."
            shown = null; front.alpha = 0f; back.alpha = 0f
        } else if (cur == null || cur !in set || shown == null) show() else preload()
    }

    private fun choose(key: String) { album = key; save(); play.clear(); idx = 0; dropReady(); paused = false; applyScan(scan) }

    /** Change the order, the photo on screen stays */
    private fun order(on: Boolean) {
        if (random == on) return
        random = on
        val files = (scan.albums.firstOrNull { it.key == album } ?: scan.albums.first()).files; val cur = play.getOrNull(idx)
        play = ArrayList(if (on) sorted(files.shuffled()) else files)
        val at = play.indexOf(cur)
        if (on && at > 0) Collections.swap(play, 0, at)
        idx = if (on) 0 else at.coerceAtLeast(0)
        dropReady(); preload()
    }

    private fun step(n: Int) {
        if (play.isEmpty()) return
        idx += n
        if (idx >= play.size && !random) idx = 0
        if (idx >= play.size) { val last = play.last(); play = ArrayList(sorted(play.shuffled())); if (play.size > 1 && play[0] == last) Collections.swap(play, 0, play.size - 1); idx = 0 }
        if (idx < 0) idx = play.size - 1
        show()
    }

    private fun dropReady() { ready?.second?.free(); ready = null }

    private fun show() {
        val path = play.getOrNull(idx) ?: return
        val my = ++job
        val r = ready
        if (r != null && r.first == path) { ready = null; swap(path, r.second); return }
        dropReady()
        disk.execute {
            val b = compose(path)
            ui.post {
                if (b == null) { if (my == job && ++fails < play.size.coerceAtMost(200)) step(1) }
                else if (my != job || !active) b.free()
                else swap(path, b)
            }
        }
        restart()
    }

    private fun compose(path: String): Pic? = try { Photos.compose(path).also { val c = Photos.caption(path); captions[path] = c; if (!days.containsKey(path)) days[path] = Photos.day(path); c.second?.let { pos -> ui.post { findPlace(pos) } } } } catch (e: Throwable) { android.util.Log.w("dingos", "Foto: $e"); null }

    private fun preload() {
        if (ready != null || play.size < 2) return
        val path = play.getOrNull(idx + 1) ?: (if (random) return else play[0])
        val my = job
        disk.execute {
            val b = compose(path)
            ui.post { if (b != null) { if (my == job && ready == null) ready = path to b else b.free() } }
        }
    }

    private fun swap(path: String, b: Pic) {
        fade?.end()
        fails = 0; shown = path; empty.visibility = View.GONE
        val old = front; val new = back
        front = new; back = old
        (new.tag as? Animator)?.cancel(); new.tag = null
        new.zoom = 1f; new.pic = b
        photoBox.bringChildToFront(new)
        val ms = when { trans == "ohne" -> 0L; quick -> 350L; trans == "kurz" -> 600L; else -> 1600L }; quick = false
        if (ms > 0) new.tag = ValueAnimator.ofFloat(1f, 1.06f).apply {
            duration = secs * 1000L + ms + 1000; interpolator = LinearInterpolator()
            addUpdateListener { new.zoom = it.animatedValue as Float }; start(); if (paused) pause()
        }
        fade = ObjectAnimator.ofFloat(new, "alpha", 0f, 1f).apply {
            duration = ms
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    fade = null
                    (old.tag as? Animator)?.cancel(); old.tag = null; old.alpha = 0f
                    val o = old.pic; old.pic = null
                    if (o != null) ui.post { o.free() }
                    preload()
                }
            })
            start()
        }
        caption(path)
        syncMenu(); restart()
    }

    private val next = Runnable { if (view == V.SLIDE && !paused) step(1) }
    private fun restart() {
        ui.removeCallbacks(next)
        (front.tag as? Animator)?.let { if (paused || view != V.SLIDE) it.pause() else it.resume() }
        if (active && view == V.SLIDE && !paused) ui.postDelayed(next, secs * 1000L)
    }

    // ---------- Views ----------
    private fun setView(v: V) {
        if (view == V.SEND) stopServer()
        view = v; menu(false); sendState = null
        panel.animate().cancel()
        if (v == V.ALBUM || v == V.SEND || v == V.SET || v == V.DAY) {
            if (panel.visibility != View.VISIBLE) { panel.alpha = 0f; panel.visibility = View.VISIBLE }
            panel.animate().alpha(1f).setDuration(250).start()
        } else if (panel.visibility == View.VISIBLE) panel.animate().alpha(0f).setDuration(250).withEndAction { panel.visibility = View.GONE; panel.removeAllViews() }.start()
        nightView.visibility = if (v == V.NIGHT) View.VISIBLE else View.GONE
        for (x in listOf(nDial, nTime, nDate)) x.visibility = if (nClock) View.VISIBLE else View.GONE
        when (v) { V.ALBUM -> openAlbums(); V.SEND -> openSend(); V.SET -> openSettings(); V.DAY -> openDay(); else -> {} }
        applyBrightness(); restart()
    }

    private fun applyBrightness() { window.attributes = window.attributes.apply { screenBrightness = if (view == V.NIGHT) 0.01f else floatArrayOf(.08f, .25f, .5f, .75f, 1f)[bri] } }

    /** Page layout as in the slideshow: content on the left, panel with title and buttons on the right. Returns the left area. */
    private fun page(title: String, sub: String, actions: List<Pair<String, () -> Unit>> = emptyList(), back: () -> Unit = { setView(V.SLIDE) }): FrameLayout {
        panel.removeAllViews()
        val left = FrameLayout(this).apply { setBackgroundColor(CARD) }
        panel.addView(left, frame(W - SIDE, FILL, Gravity.START))
        sidePart(title, sub, actions, back)
        return left
    }

    /** Right part of a page, can be replaced without touching the content on the left */
    private fun sidePart(title: String, sub: String, actions: List<Pair<String, () -> Unit>>, back: () -> Unit) {
        while (panel.childCount > 1) panel.removeViewAt(1)
        val c = box(false, Gravity.CENTER)
        c.addView(text(title, 42f, INK).apply { gravity = Gravity.CENTER; maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
        c.addView(View(this).apply { setBackgroundColor(MUTED) }, lin(40, 1, t = 20, b = 20))
        if (sub.isNotEmpty()) c.addView(text(sub, 16f, MUTED, mono).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) })
        actions.forEachIndexed { i, (n, f) -> c.addView(pill(n) { f() }, lin(260, 56, t = if (i == 0) 32 else 12)) }
        panel.addView(c, frame(SIDE - 56, FILL, Gravity.END, r = 28, b = 90))
        panel.addView(pill("Zurück") { back() }, frame(260, 56, Gravity.BOTTOM or Gravity.END, r = (SIDE - 260) / 2, b = 40))
    }

    // ---------- Manage albums and photos ----------
    private val thumbs = android.util.LruCache<String, Bitmap>(160)
    private val thumbJobs = Executors.newSingleThreadExecutor()
    private fun thumb(path: String, img: ImageView, w: Int, h: Int) {
        val k = "$path|$w"; img.tag = k; img.setImageBitmap(thumbs.get(k)); if (thumbs.get(k) != null) return
        thumbJobs.execute {
            if (view != V.ALBUM || img.tag != k) return@execute
            val b = try { Photos.thumb(path, w, h) } catch (e: Throwable) { null } ?: return@execute
            ui.post { thumbs.put(k, b); if (img.tag == k) img.setImageBitmap(b) }
        }
    }
    private fun count(n: Int) = if (n == 1) "1 Foto" else "$n Fotos"

    private fun openAlbums() {
        inAlbum = null; picked.clear()
        val heic = if (scan.heic > 0) "\n\n${scan.heic} HEIC-Dateien vom iPhone kann der Rahmen nicht anzeigen." else ""
        val left = page("Alben", (if (scan.albums.all { it.files.isEmpty() }) "Noch keine Fotos" else "Antippen zum Ansehen, Abspielen und Verwalten") + heic)
        val list = box(false, Gravity.START).apply { setPadding(48, 36, 0, 12) }
        scan.albums.filter { it.files.isNotEmpty() }.chunked(3).forEach { row ->
            val r = box(true, Gravity.TOP)
            row.forEach { a ->
                val img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(LINE) }
                val t = box(false, Gravity.START).apply {
                    addView(img, FILL, 180)
                    addView(text(a.title, 28f, INK).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, lin(FILL, WRAP, t = 8))
                    addView(text(count(a.files.size) + if (a.key == album) ", läuft" else "", 15f, MUTED, mono))
                    setOnClickListener { openPhotos(a.key) }
                }
                r.addView(t, lin(253, WRAP, r = 25)); thumb(a.files.first(), img, 253, 180)
            }
            list.addView(r, lin(WRAP, WRAP, b = 28))
        }
        left.addView(ScrollView(this).apply { addView(list) }, FILL, FILL)
    }

    private var inAlbum: String? = null
    private val picked = LinkedHashSet<String>()

    private fun openPhotos(key: String) {
        var a = scan.albums.firstOrNull { it.key == key && it.files.isNotEmpty() } ?: return openAlbums()
        val files = ArrayList(a.files)
        inAlbum = key; picked.retainAll(a.files)
        val left = page(a.title, "") { openAlbums() }
        val grid = GridView(this).apply { numColumns = 4; horizontalSpacing = 16; verticalSpacing = 16; stretchMode = GridView.STRETCH_COLUMN_WIDTH; setPadding(48, 36, 48, 36); clipToPadding = false; selector = ColorDrawable(0) }
        val ad = object : ArrayAdapter<String>(this, 0, files) {
            override fun getView(i: Int, v: View?, g: ViewGroup): View {
                val f = v as? FrameLayout ?: FrameLayout(this@MainActivity).apply {
                    layoutParams = AbsListView.LayoutParams(FILL, 190)
                    addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(LINE) }, FILL, FILL)
                    addView(FrameLayout(context).apply { background = GradientDrawable().apply { setColor(0x66EBDCC3); setStroke(4, INK) }
                        addView(icon(R.drawable.ic_check, PAPER).apply { setBackgroundColor(INK); setPadding(6, 6, 6, 6) }, frame(40, 40, Gravity.TOP or Gravity.END)) }, FILL, FILL)
                }
                val img = f.getChildAt(0) as ImageView; val k = "${files[i]}|190"
                if (img.tag != k || thumbs.get(k) == null) thumb(files[i], img, 190, 190)
                f.getChildAt(1).visibility = if (files[i] in picked) View.VISIBLE else View.GONE
                f.contentDescription = "Foto ${i + 1}"
                return f
            }
        }
        // The grid stays in place, only check marks and the buttons on the right are refreshed
        fun refresh() { ad.notifyDataSetChanged(); photoSide(a) { if (view == V.ALBUM && grid.isAttachedToWindow) it() } }
        redraw = ::refresh
        grid.adapter = ad
        grid.setOnItemClickListener { _, _, i, _ -> val f = files[i]; if (!picked.remove(f)) picked.add(f); refresh() }
        left.addView(grid, FILL, FILL)
        // After deleting, moving and renaming only swap the content, the position stays
        reload = {
            val b = scan.albums.firstOrNull { it.key == inAlbum && it.files.isNotEmpty() }
            if (b == null) openAlbums() else { a = b; picked.retainAll(b.files); files.clear(); files.addAll(b.files); refresh() }
        }
        refresh()
    }

    private var redraw: () -> Unit = {}
    private var reload: () -> Unit = {}

    private fun photoSide(a: Album, ifOpen: (() -> Unit) -> Unit) {
        val n = picked.size; val sel = picked.toList()
        val acts: List<Pair<String, () -> Unit>> = if (n == 0) listOfNotNull(
            "Abspielen" to { setView(V.SLIDE); choose(a.key) },
            "Alle auswählen" to { picked.addAll(a.files); redraw() },
            if (a.key.startsWith("dir:") && a.title != Photos.phoneDir.name) "Umbenennen" to { renameAlbum(a.title) } else null)
        else listOf(
            "Drehen" to { rotate(sel) { ifOpen { redraw() } } },
            "Verschieben" to { moveTo(sel) },
            (if (favs.containsAll(sel)) "Kein Favorit" else "Favorit") to { if (favs.containsAll(sel)) favs.removeAll(sel) else favs.addAll(sel); picked.clear(); save()
                rescan { ifOpen { reload() } } },
            "Löschen" to { sheet(if (n == 1) "Foto löschen?" else "$n Fotos löschen?", text(if (n == 1) "Es wird endgültig vom Rahmen gelöscht." else "Sie werden endgültig vom Rahmen gelöscht.", 18f, MUTED, mono), 720, false, listOf("Löschen" to {
                work { val gone = Photos.delete(applicationContext, sel); { favs.removeAll(gone); gone.forEach { Photos.extra.remove(it) }; saveTurns(); say(if (gone.size == n) count(n) + " gelöscht" else "${gone.size} von $n gelöscht") } } })); Unit },
            "Auswahl aufheben" to { picked.clear(); redraw() })
        sidePart(a.title, if (n == 0) count(a.files.size) + "\nZum Auswählen antippen" else "$n von ${a.files.size} ausgewählt", acts) { openAlbums() }
    }

    /** Runs a file operation in the background, then rescans and refreshes the view */
    private fun work(job: () -> (() -> Unit)) {
        disk.execute {
            val after = try { job() } catch (e: Exception) { android.util.Log.w("dingos", "Verwalten: $e"); { say("Das hat nicht geklappt") } }
            ui.post { after(); picked.clear(); save(); rescan { if (view == V.ALBUM) { if (inAlbum != null) reload() else openAlbums() } } }
        }
    }
    private fun renamed(m: Map<String, String>) { m.forEach { (a, b) -> if (favs.remove(a)) favs.add(b); Photos.extra.remove(a)?.let { Photos.extra[b] = it } }; saveTurns() }

    private fun moveTo(sel: List<String>) {
        fun go(name: String?) = work { val m = Photos.move(applicationContext, sel, name); { renamed(m); say(count(m.size) + " verschoben") } }
        val dirs = scan.albums.filter { it.key.startsWith("dir:") && it.key != inAlbum }
        val loose = sel.all { java.io.File(it).parentFile == Photos.root }
        val top = if (loose) listOf("Neues Album" to "") else listOf("Neues Album" to "", "Kein Album" to "nur unter Alle Fotos")
        pick("Verschieben nach", top + dirs.map { it.title to count(it.files.size) }) { i ->
            if (i >= top.size) go(dirs[i - top.size].title)
            else if (i == 1) go(null)
            else ask("Neues Album", "Name", "", "Anlegen") { val n = Photos.cleanName(it); if (n.isEmpty()) say("Bitte einen Namen eingeben") else go(n) }
        }
    }

    private fun renameAlbum(old: String) = ask("Album umbenennen", "Name", old, "Speichern") {
        val n = Photos.cleanName(it)
        if (n.isEmpty()) say("Bitte einen Namen eingeben")
        else if (n != old) work { val m = Photos.rename(applicationContext, old, n); {
            if (m == null) say("Diesen Namen gibt es schon") else { renamed(m); if (album == "dir:$old") album = "dir:$n"; inAlbum = "dir:$n" } } }
    }

    // ---------- Send ----------
    @Suppress("DEPRECATION")
    private fun wifi(): Pair<String, String>? {
        val i = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager).connectionInfo ?: return null
        val a = i.ipAddress
        if (a == 0) return null
        return i.ssid.trim('"') to "${a and 255}.${a shr 8 and 255}.${a shr 16 and 255}.${a ushr 24}"
    }

    private fun stopServer() { server?.let { s -> Thread { s.stop() }.start() }; server = null }

    private fun openSend() {
        val left = page("Fotos vom Handy", "Direkt auf den Rahmen, ohne Cloud. Der Zugang endet, sobald du diese Seite schließt.")
        val w = wifi()
        if (w == null) {
            val c = box(false, Gravity.CENTER)
            c.addView(text("Der Rahmen ist nicht mit dem WLAN verbunden.", 32f, INK)); c.addView(pill("WLAN einrichten") { openWifi() }, lin(WRAP, 56, t = 28))
            left.addView(c, FILL, FILL); return
        }
        val s = try { UploadServer(applicationContext) { n -> ui.post { touched = SystemClock.elapsedRealtime(); sendState?.text = if (n == 1) "1 Foto empfangen" else "$n Fotos empfangen"; rescan() } } }
            catch (e: Exception) { left.addView(text("Der Empfang konnte nicht gestartet werden.", 32f, INK), frame(WRAP, WRAP, Gravity.CENTER)); return }
        server = s; s.start()
        val m = QRCodeWriter().encode("http://${w.second}:${s.port}/${s.token}", BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
        val bm = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        for (y in 0 until m.height) for (x in 0 until m.width) bm.setPixel(x, y, if (m[x, y]) INK else CARD)
        val qr = ImageView(this).apply { setImageDrawable(BitmapDrawable(resources, Bitmap.createScaledBitmap(bm, m.width * 12, m.height * 12, false))); scaleType = ImageView.ScaleType.FIT_CENTER; background = round(CARD, 2f, LINE); setPadding(36, 36, 36, 36) }
        val t = box(false, Gravity.START)
        listOf("Handy mit dem WLAN \u201E${w.first}\u201C verbinden", "Code mit der Kamera scannen", "Fotos auswählen und senden").forEachIndexed { i, x ->
            t.addView(text("${i + 1}", 16f, MUTED, mono)); t.addView(text(x, 32f, INK), lin(WRAP, WRAP, b = 24)) }
        sendState = text("", 20f, INK, mono); t.addView(sendState, lin(WRAP, WRAP, t = 4))
        val r = box(true); r.addView(qr, 380, 380); r.addView(t, lin(FILL, WRAP, l = 44))
        left.addView(r, frame(FILL, FILL, Gravity.TOP, l = 48, r = 48))
    }

    private fun openWifi() = try { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).putExtra("extra_prefs_show_button_bar", true)) } catch (e: ActivityNotFoundException) { say("WLAN-Einstellungen nicht gefunden") }

    // ---------- Settings ----------
    private fun openSettings() {
        val left = page(greeting(), "")
        (panel.getChildAt(1) as LinearLayout).apply {
            addView(text("was soll sich ändern?", 30f, INK).apply { gravity = Gravity.CENTER })
            // Hidden on purpose, so the greeting feels like part of the frame
            getChildAt(0).setOnLongClickListener { askGreeting(); true }
        }
        panel.addView(text("Aufnahmeorte:\n© OpenStreetMap-Mitwirkende", 13f, MUTED, mono).apply { gravity = Gravity.CENTER }, frame(SIDE, WRAP, Gravity.BOTTOM or Gravity.END, b = 112))
        val rows = box(false, Gravity.START)
        fun row(label: String, sub: String, vararg right: View) {
            val r = box(true); val l = box(false, Gravity.START)
            l.addView(text(label, 28f, INK)); l.addView(text(sub, 14f, MUTED, mono))
            r.addView(l, LinearLayout.LayoutParams(0, WRAP, 1f))
            right.forEach { r.addView(it, lin(WRAP, 52, l = 8)) }
            rows.addView(r, lin(FILL, 70)); rows.addView(View(this).apply { setBackgroundColor(LINE) }, lin(FILL, 1))
        }
        fun done() { save(); openSettings() }
        fun switch(on: Boolean, name: String, click: () -> Unit) = Toggle(on).apply { contentDescription = name; setOnClickListener { click(); done() } }
        row("WLAN", wifi()?.let { "Verbunden mit ${it.first}" } ?: "Nicht verbunden", pill("Ändern") { openWifi() })
        row("Ort für das Wetter", p.getString("city", null) ?: "Noch nicht gewählt", pill("Ändern") { askCity() })
        row("Anzeigedauer", "Zeit pro Foto", *listOf(7, 15, 30, 60, 300).map { n -> pill(if (n < 120) "$n s" else "${n / 60} min", secs == n) { secs = n; done() } }.toTypedArray())
        row("Reihenfolge", if (random) "Jede Runde neu gemischt" else "Nach Album und Dateiname", pill("Zufällig", random) { order(true); done() }, pill("Der Reihe nach", !random) { order(false); done() })
        row("Übergang", "Überblendung der Fotos", *listOf("weich" to "Weich", "kurz" to "Kurz", "ohne" to "Ohne").map { (k, n) -> pill(n, trans == k) { trans = k; done() } }.toTypedArray())
        row("Uhr", "Uhrzeit und Datum", switch(clock, "Uhr") { clock = !clock; showInfo() })
        row("Wetter", source().name, pill("Quelle") { askSource() }, switch(weather, "Wetter") { weather = !weather; wxTry = 0; showInfo() })
        row("Ort und Datum im Foto", "Wenn die Seitenleiste ausgeblendet ist", switch(stamp, "Ort und Datum im Foto") { stamp = !stamp; showInfo() })
        row("Nachtabschaltung", "${hm(nFrom)} bis ${hm(nTo)} Uhr, " + if (nClock) "gedimmte Uhr" else "ganz dunkel", pill("Ändern") { askNight() }, switch(night, "Nachtabschaltung") { night = !night })
        row("Helligkeit", "Stufe ${bri + 1} von 5", pill("Dunkler") { bri = (bri - 1).coerceAtLeast(0); applyBrightness(); done() }, pill("Heller") { bri = (bri + 1).coerceAtMost(4); applyBrightness(); done() })
        val n = fresh
        row("Updates", if (n != null) "Version ${n.version} ist da" else "Version ${BuildConfig.VERSION_NAME}, " + if (auto) "lädt neue Versionen selbst" else "automatische Updates aus",
            if (n != null) pill("Installieren", true) { askUpdate(n) } else pill("Nach Updates suchen") { findUpdate() },
            switch(auto, "Automatische Updates") { auto = !auto; updAt = 0 })
        left.addView(rows, frame(FILL, WRAP, Gravity.TOP, l = 48, t = 10, r = 48))
    }

    // ---------- Updates ----------
    private fun found(r: Release?, ok: Boolean) { fresh = r; loaded = ok; updBusy = false; if (active && view == V.SET) openSettings() }

    /** Looks for a new version and loads it in the background. Errors stay silent, the next attempt comes on its own. */
    private fun autoUpdate() {
        updBusy = true; val c = applicationContext
        net.execute {
            var r = fresh; var ok = loaded; var wait = 12 * 3_600_000L
            try {
                r = Update.check(c); ok = false
                if (r == null) Update.tidy(c)
                else if (Update.worthIt(c, r)) try { Update.load(c, r); ok = true } catch (e: UpdateError) { if (e.broken) Update.failed(c, r.sha); throw e }
            } catch (e: Exception) { android.util.Log.w("dingos", "Update: $e"); wait = 3_600_000 }
            ui.post { updAt = SystemClock.elapsedRealtime() + wait; found(r, ok) }
        }
    }

    /** Good moment for the dialog: somebody just used the slideshow by day, and is done with it */
    private val offer: Runnable = object : Runnable {
        override fun run() {
            val r = fresh
            if (!auto || !loaded || r == null || !active || updBusy || dark || today == 0 || view != V.SLIDE || welcome != null || !Update.mayAsk(applicationContext, r, today)) return
            if (menu.visibility == View.VISIBLE) { ui.postDelayed(this, 1000); return }
            Update.asked(applicationContext, r, today); install(r)
        }
    }

    private fun findUpdate() {
        if (updBusy) { say("Suche läuft"); return }
        if (wifi() == null) { say("Der Rahmen ist nicht mit dem WLAN verbunden"); return }
        if (!timeOk) { say("Die Uhr ist noch nicht gestellt, bitte kurz warten"); return }
        updBusy = true; say("Suche läuft")
        net.execute {
            try {
                val r = Update.check(applicationContext)
                ui.post { found(r, r != null && r == fresh && loaded); if (r == null) say("DingOS ist aktuell") else if (active && view == V.SET) askUpdate(r) }
            } catch (e: Exception) { android.util.Log.w("dingos", "Update: $e"); ui.post { updBusy = false; say((e as? UpdateError)?.message ?: "Das hat nicht geklappt") } }
        }
    }

    private fun askUpdate(r: Release) {
        sheet("Version ${r.version} ist da", text("Fotos und Einstellungen bleiben erhalten. Gleich fragt Android noch einmal nach, dort bitte \u201EInstallieren\u201C antippen.", 18f, MUTED, mono), 720, false, listOf("Installieren" to { install(r) }))
    }

    /** Loads the file if needed, then Android asks */
    private fun install(r: Release) {
        if (updBusy) { say("Update wird geladen"); return }
        updBusy = true; if (!loaded) say("Update wird geladen")
        net.execute {
            try {
                Update.load(applicationContext, r)
                if (active) Update.install(applicationContext, r)
                ui.post { found(r, true) }
            } catch (e: Exception) {
                android.util.Log.w("dingos", "Update: $e"); if ((e as? UpdateError)?.broken == true) Update.failed(applicationContext, r.sha)
                ui.post { found(r, false); say((e as? UpdateError)?.message ?: "Das hat nicht geklappt") }
            }
        }
    }

    /** An empty field restores the default greeting */
    private fun askGreeting() = ask("Begrüßung", "Hallo,", p.getString("greeting", null) ?: "", "Speichern") {
        p.edit().apply { if (it.isEmpty()) remove("greeting") else putString("greeting", it.take(60)) }.apply(); showInfo(); openSettings()
    }

    private fun hm(m: Int) = String.format(Locale.GERMANY, "%02d:%02d", m / 60, m % 60)

    private fun askNight() {
        var a = nFrom; var b = nTo; var c = nClock
        val body = box(false, Gravity.START)
        fun draw() {
            body.removeAllViews(); touched = SystemClock.elapsedRealtime()
            fun line(name: String, vararg v: View) {
                val l = box(true); l.addView(text(name, 28f, INK), LinearLayout.LayoutParams(0, WRAP, 1f)); v.forEach { l.addView(it, lin(WRAP, 56, l = 10)) }
                body.addView(l, lin(FILL, 76))
            }
            fun time(name: String, m: Int, set: (Int) -> Unit) = line(name,
                pill("\u2212") { set((m + 1410) % 1440); draw() }.apply { contentDescription = "$name früher" },
                text(hm(m), 24f, INK, mono).apply { gravity = Gravity.CENTER; minWidth = 110 },
                pill("+") { set((m + 30) % 1440); draw() }.apply { contentDescription = "$name später" })
            time("Beginn", a) { a = it }; time("Ende", b) { b = it }
            line("Anzeige", pill("Gedimmte Uhr", c) { c = true; draw() }, pill("Ganz dunkel", !c) { c = false; draw() })
        }
        draw()
        sheet("Nachtabschaltung", body, 720, false, listOf("Speichern" to {
            if (a == b) say("Beginn und Ende müssen verschieden sein") else { nFrom = a; nTo = b; nClock = c; night = true; save(); openSettings() }
        }))
    }

    private inner class Toggle(val on: Boolean) : View(this) {
        private val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.5f }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(84, 52)
        override fun onDraw(c: Canvas) {
            q.color = INK; q.style = if (on) Paint.Style.FILL else Paint.Style.STROKE; c.drawRoundRect(1f, 6f, 83f, 46f, 20f, 20f, q)
            q.style = Paint.Style.FILL; q.color = if (on) PAPER else INK; c.drawCircle(if (on) 63f else 21f, 26f, 13f, q)
        }
    }

    // ---------- Dialogs ----------
    private fun sheet(title: String, body: View, w: Int, keys: Boolean, buttons: List<Pair<String, () -> Unit>>): Dialog {
        val d = Dialog(this); d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val c = box(false, Gravity.START).apply { setPadding(36, 24, 36, 24) }
        c.addView(text(title, 36f, INK), lin(WRAP, WRAP, b = 10)); c.addView(body, lin(FILL, WRAP))
        val r = box(true, Gravity.END)
        r.addView(pill("Abbrechen") { d.dismiss() }, lin(WRAP, 52))
        buttons.forEach { (n, f) -> r.addView(pill(n, n == buttons.last().first) { d.dismiss(); f() }, lin(WRAP, 52, l = 10)) }
        c.addView(r, lin(FILL, WRAP, t = 18)); d.setContentView(c)
        d.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply { setColor(CARD); setStroke(1, LINE) })
            if (keys) { setGravity(Gravity.TOP); attributes = attributes.apply { y = 24 }; setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING) }
            decorView.systemUiVisibility = window.decorView.systemUiVisibility
        }
        d.show(); d.window?.setLayout(w, WRAP)
        return d
    }

    private fun pick(title: String, items: List<Pair<String, String>>, cur: Int = -1, go: (Int) -> Unit) {
        val l = box(false, Gravity.START); var d: Dialog? = null
        items.forEachIndexed { i, (a, b) ->
            val r = box(true).apply { background = round(0, 0f); setPadding(12, 0, 12, 0); setOnClickListener { touched = SystemClock.elapsedRealtime(); d?.dismiss(); go(i) } }
            val t = box(false, Gravity.START); t.addView(text(a, 28f, INK).apply { maxLines = 1 }); if (b.isNotEmpty()) t.addView(text(b, 15f, MUTED, mono).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            r.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f)); if (i == cur) r.addView(icon(R.drawable.ic_check, INK), 32, 32)
            l.addView(r, lin(FILL, 79)); l.addView(View(this).apply { setBackgroundColor(LINE) }, lin(FILL, 1))
        }
        val s = ScrollView(this).apply { addView(l) }
        d = sheet(title, FrameLayout(this).apply { addView(s, FrameLayout.LayoutParams(FILL, if (items.size > 6) 480 else WRAP)) }, 720, false, emptyList())
    }

    private fun field(h: String, v: String, type: Int) = EditText(this).apply {
        hint = h; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24f); setTextColor(INK); setHintTextColor(MUTED); inputType = InputType.TYPE_CLASS_TEXT or type
        typeface = mono; imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI; setSingleLine(); setText(v)
    }

    private fun ask(title: String, hint: String, v: String, ok: String, go: (String) -> Unit) {
        val e = field(hint, v, InputType.TYPE_TEXT_FLAG_CAP_WORDS); e.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        val d = sheet(title, e, 720, true, listOf(ok to { go(e.text.toString().trim()) }))
        e.setSelection(e.text.length); e.setOnEditorActionListener { _, _, _ -> d.dismiss(); go(e.text.toString().trim()); true }
    }

    private fun askSource() {
        val cur = source().key; val o = own()
        val list = Weather.sources + listOfNotNull(o?.let { Source("own", it.name, "eigene Quelle") }, Source("", if (o == null) "Eigene Quelle einrichten" else "Eigene Quelle ändern", "Adresse eines beliebigen Dienstes mit JSON-Daten"))
        pick("Quelle für das Wetter", list.map { it.name to it.hint }, list.indexOfFirst { it.key == cur }) { i ->
            if (list[i].key.isEmpty()) askOwn()
            else {
                p.edit().putString("source", list[i].key).apply()
                wx = null; showInfo(); openSettings()
                if (p.getString("lat", null) == null && list[i].key != "own") say("Bitte noch den Ort wählen") else loadWeather(true)
            }
        }
    }

    private fun askOwn() {
        val o = own()
        val url = field("https://...", o?.url ?: "https://", InputType.TYPE_TEXT_VARIATION_URI)
        val token = field(if (o != null && o.value.isNotEmpty()) "Token ist gespeichert" else "Token, nur falls nötig", "", InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        val f = box(false, Gravity.START).apply { addView(text("Adresse mit JSON-Daten, Temperatur in °C. {lat} und {lon} werden durch deinen Ort ersetzt.", 16f, MUTED, mono)); addView(url, FILL, WRAP); addView(token, FILL, WRAP) }
        val rest = if (o == null) emptyList() else listOf("Entfernen" to {
            p.edit().apply { listOf("ownName", "ownUrl", "ownHeader", "ownValue", "ownTemp", "ownCond").forEach { remove(it) }; if (source().key == "own") remove("source") }.apply()
            openSettings(); loadWeather(true)
        })
        sheet("Eigene Quelle", f, 1000, true, rest + ("Prüfen" to { checkOwn(url.text.toString().trim(), token.text.toString().trim()) }))
        url.setSelection(url.text.length)
    }

    private fun checkOwn(url: String, token: String) {
        val u = try { java.net.URL(url) } catch (e: Exception) { null }
        if (u == null || u.host.isEmpty()) { say("Die Adresse ist nicht gültig"); return }
        val la = p.getString("lat", null) ?: ""; val lo = p.getString("lon", null) ?: ""
        if (la.isEmpty() && "{lat}" in url) { say("Bitte zuerst den Ort wählen"); return }
        val old = own()
        // Reuse a stored token only for the same server
        val value = if (token.isNotEmpty()) "Bearer $token" else old?.takeIf { try { java.net.URL(it.url).let { a -> a.protocol == u.protocol && a.authority == u.authority } } catch (e: Exception) { false } }?.value ?: ""
        val o = Own(u.host.removePrefix("api.").removePrefix("www."), url, if (value.isEmpty()) "" else "Authorization", value, "", "")
        say("Daten werden abgerufen")
        net.execute {
            val r = try { Weather.fields(Weather.fetchOwn(applicationContext, o, la, lo)) } catch (e: Exception) { ui.post { say(e.message ?: "Das hat nicht geklappt") }; return@execute }
            ui.post {
                if (!active || isFinishing) return@post
                val t = Weather.tempFields(r); val cond = Weather.condField(r)
                fun use(path: String) {
                    p.edit().putString("ownName", o.name).putString("ownUrl", o.url).putString("ownHeader", o.header).putString("ownValue", o.value).putString("ownTemp", path).putString("ownCond", cond).putString("source", "own").apply()
                    wx = null; showInfo(); if (view == V.SET) openSettings(); loadWeather(true)
                }
                if (t.isEmpty()) say("In den Daten steckt keine Temperatur")
                else if (t.size == 1) use(t[0].first)
                else pick("Welcher Wert ist die Temperatur?", t.map { it.second to it.first }) { use(t[it].first) }
            }
        }
    }

    private fun askCity() {
        ask("Ort für das Wetter", "Stadt oder Gemeinde", "", "Suchen") { findCity(it) }
    }

    private fun findCity(q: String) {
        if (q.length < 2) return
        say("Suche läuft")
        net.execute {
            val r = try { Weather.search(applicationContext, q) } catch (e: Exception) { android.util.Log.w("dingos", "Ort: $e"); null }
            ui.post {
                if (!active || isFinishing) return@post
                if (r == null) { say("Keine Internetverbindung"); return@post }
                if (r.isEmpty()) { say("Kein Ort gefunden"); return@post }
                pick("Ort wählen", r.map { it.name to it.detail }) { i ->
                    p.edit().putString("city", r[i].name).putString("lat", r[i].lat.toString()).putString("lon", r[i].lon.toString()).apply()
                    wx = null; showInfo(); loadWeather(); if (view == V.SET) openSettings()
                }
            }
        }
    }
}
