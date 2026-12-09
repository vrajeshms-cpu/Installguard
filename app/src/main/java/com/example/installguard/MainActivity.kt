package com.example.installguard

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private object C {
    val bg = 0xFFF6F5F1.toInt()
    val card = 0xFFFFFFFF.toInt()
    val line = 0xFFE6E3DC.toInt()
    val field = 0xFFF1EFE8.toInt()
    val ink = 0xFF1F1E1D.toInt()
    val muted = 0xFF6B6A66.toInt()
    val green = 0xFF0F6E56.toInt()
    val greenTint = 0xFFE1F5EE.toInt()
    val amber = 0xFF854F0B.toInt()
    val amberSolid = 0xFFBA7517.toInt()
    val amberTint = 0xFFFAEEDA.toInt()
    val red = 0xFFA32D2D.toInt()
}

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = C.bg
        window.navigationBarColor = C.bg
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or 0x00000010
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(C.bg)
            isFillViewport = true
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        if (Policy.isOwner(this)) {
            Policy.reblockIfExpired(this)
            ActivityLog.schedule(this)
        }
        render()
    }

    private fun render() {
        root.removeAllViews()
        when {
            !Policy.isOwner(this) -> setupScreen()
            !Policy.hasPin(this) -> createPinScreen()
            else -> mainScreen()
        }
    }

    // ================= Screens =================

    private fun setupScreen() {
        header("Install Guard", "One-time setup. This takes about five minutes.")
        val cmd = "adb shell dpm set-device-owner com.example.installguard/.AdminReceiver"
        val box = TextView(this).apply {
            text = cmd
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            setTextColor(0xFFE8E6DF.toInt())
            setTextIsSelectable(true)
            background = shape(C.ink, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        step(1, "Use a phone with no accounts signed in, or factory reset it.")
        step(2, "Turn on Developer options and USB debugging, then connect the phone to a computer.")
        val cmdBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(box)
            addView(btn("Copy command", 1) {
                val cm = getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("command", cmd))
                toast("Copied")
            }, lp(10))
        }
        step(3, "Run this command on the computer:", cmdBlock)
        step(4, "Reopen this app. You can add your accounts back afterwards.")
        add(btn("Check again", 0) { render() }, 20)
    }

    private fun createPinScreen() {
        header("Create a PIN", "You'll need it to allow any install. Use 4 to 8 digits.")
        val c = card()
        val pin = pinField("New PIN")
        val confirm = pinField("Confirm PIN")
        c.addView(pin)
        c.addView(confirm, lp(10))
        add(c, 20)
        add(btn("Turn on protection", 0) {
            val p = pin.text.toString()
            when {
                p.length !in 4..8 -> toast("PIN must be 4 to 8 digits")
                p != confirm.text.toString() -> toast("PINs don't match")
                else -> {
                    Policy.setPin(this, p)
                    Policy.block(this)
                    render()
                }
            }
        }, 16)
    }

    private fun mainScreen() {
        val blocked = Policy.isBlocked(this)
        header("Install Guard", "Keeps this phone free of unwanted apps")

        val hero = card(20, if (blocked) C.greenTint else C.amberTint, 0).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val circle = TextView(this).apply {
            text = if (blocked) "✓" else "!"
            textSize = 34f
            typeface = medium
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (blocked) C.green else C.amberSolid)
            }
        }
        hero.addView(circle, LinearLayout.LayoutParams(dp(72), dp(72)))
        hero.addView(
            tv(if (blocked) "Installs are blocked" else "Installs are allowed", 22f,
                if (blocked) C.green else C.amber, true).apply { gravity = Gravity.CENTER },
            lp(14)
        )
        val until = Policy.unblockUntil(this)
        val sub = when {
            blocked -> "No app can be installed, and this app can't be removed."
            until > 0 -> "Blocks again at " +
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(until))
            else -> "Tap below to block installs again."
        }
        hero.addView(tv(sub, 14f, C.muted).apply { gravity = Gravity.CENTER }, lp(4))
        add(hero, 16)

        if (blocked) {
            add(btn("Allow installs for 10 minutes", 0) {
                askPin { Policy.unblock(this, 10); render() }
            }, 16)
        } else {
            add(btn("Block installs now", 0) { Policy.block(this); render() }, 16)
        }

        add(tv("Controls", 13f, C.muted, true), 24)
        add(group(listOf(
            row("Block games and apps", "Suspend games and chosen apps") { askPin { appsScreen() } },
            row("Block websites", "Chrome list and DNS filter") { askPin { sitesScreen() } },
            row("Activity log", "Apps opened in the last 7 days") { askPin { logScreen() } }
        )), 8)

        add(tv("Security", 13f, C.muted, true), 24)
        add(group(listOf(
            row("Change PIN", null) { askPin { changePinScreen() } },
            row("Remove protection", "Allow installs and make this app removable", C.red) {
                askPin { confirmRemove() }
            }
        )), 8)
    }

    private fun changePinScreen() {
        root.removeAllViews()
        header("Change PIN", "Choose a new PIN, 4 to 8 digits.", back = true)
        val c = card()
        val pin = pinField("New PIN")
        c.addView(pin)
        add(c, 20)
        add(btn("Save PIN", 0) {
            if (pin.text.length in 4..8) {
                Policy.setPin(this, pin.text.toString())
                toast("PIN changed")
                render()
            } else toast("PIN must be 4 to 8 digits")
        }, 16)
    }

    private fun confirmRemove() {
        AlertDialog.Builder(this)
            .setTitle("Remove protection?")
            .setMessage("Installs will be allowed and this app can be uninstalled.")
            .setPositiveButton("Remove") { _, _ -> Policy.removeProtection(this); render() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun appsScreen() {
        root.removeAllViews()
        header("Games and apps", "Blocked apps are greyed out and can't be opened.", back = true)
        var games = Policy.blockGames(this)
        add(group(listOf(
            switchRow("Block all games", "Every app that declares itself a game", games) { games = it }
        )), 16)

        val chosen = HashSet<String>(Policy.blockedPackages(this))
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        add(tv("Pick individual apps", 13f, C.muted, true), 24)
        add(group(apps.map { (pkg, label) ->
            switchRow(label, null, pkg in chosen) { on ->
                if (on) { chosen.add(pkg) } else { chosen.remove(pkg) }
            }
        }), 8)
        add(btn("Save", 0) {
            val msg = runCatching { Policy.saveAppBlocks(this, games, chosen); "Saved" }
                .getOrElse { "Failed: ${it.message}" }
            toast(msg); render()
        }, 20)
    }

    private fun sitesScreen() {
        root.removeAllViews()
        header("Websites", "Block sites you don't want opened.", back = true)

        val a = card()
        a.addView(tv("Blocked in Chrome", 16f, C.ink, true))
        a.addView(tv("One site per line, for example roblox.com. Incognito is turned off.", 13f, C.muted), lp(2))
        val sites = field("roblox.com", multi = true, text = Policy.blockedSites(this))
        a.addView(sites, lp(10))
        add(a, 16)

        val b = card()
        b.addView(tv("DNS filter (all browsers)", 16f, C.ink, true))
        b.addView(tv("Optional. Paste a Private DNS hostname from a filtering service such as NextDNS. Leave empty to skip.", 13f, C.muted), lp(2))
        val dns = field("abc123.dns.nextdns.io", text = Policy.dnsHost(this))
        b.addView(dns, lp(10))
        add(b, 12)

        add(btn("Save", 0) {
            val msg = runCatching {
                Policy.saveSiteBlocks(this, sites.text.toString(), dns.text.toString())
            }.getOrElse { "Failed: ${it.message}" }
            toast(msg); render()
        }, 20)
    }

    private fun logScreen() {
        root.removeAllViews()
        header("Activity log", "Apps opened in the last 7 days", back = true)
        if (!ActivityLog.hasAccess(this)) {
            val c = card()
            c.addView(tv("Usage access needed", 17f, C.ink, true))
            c.addView(tv("Allow Install Guard under Usage access so it can record which apps are opened. Then come back here.", 14f, C.muted), lp(6))
            add(c, 16)
            add(btn("Open usage access settings", 0) {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }, 12)
            return
        }
        ActivityLog.collect(this)
        val sessions = ActivityLog.sessions(this)

        if (sessions.isEmpty()) {
            val c = card()
            c.addView(tv("Nothing recorded yet", 16f, C.ink, true))
            c.addView(tv("Check again after the phone has been used for a while.", 14f, C.muted), lp(4))
            add(c, 16)
        }

        val totals = HashMap<String, Long>()
        for (s in sessions) totals[s.pkg] = (totals[s.pkg] ?: 0L) + (s.end - s.start)
        val top = totals.entries.sortedByDescending { it.value }.take(5)
        if (top.isNotEmpty()) {
            add(tv("Most used", 13f, C.muted, true), 20)
            val c = card()
            val max = top.first().value.coerceAtLeast(1L)
            top.forEachIndexed { i, entry ->
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                line.addView(tv(name(entry.key), 15f, C.ink, true), LinearLayout.LayoutParams(0, WRAP, 1f))
                line.addView(tv(dur(entry.value), 14f, C.muted))
                c.addView(line, lp(if (i == 0) 0 else 14))
                val pct = (entry.value * 100 / max).toInt().coerceIn(3, 100)
                val track = LinearLayout(this).apply {
                    weightSum = 100f
                    background = shape(C.field, 4)
                }
                track.addView(View(this).apply { background = shape(C.green, 4) },
                    LinearLayout.LayoutParams(0, dp(8), pct.toFloat()))
                track.addView(View(this), LinearLayout.LayoutParams(0, dp(8), (100 - pct).toFloat()))
                c.addView(track, LinearLayout.LayoutParams(MATCH, dp(8)).apply { topMargin = dp(6) })
            }
            add(c, 8)
        }

        val dayFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        for ((day, list) in sessions.reversed().groupBy { dayFmt.format(Date(it.start)) }) {
            add(tv(day, 13f, C.muted, true), 20)
            add(group(list.map { s ->
                logRow(timeFmt.format(Date(s.start)), name(s.pkg), dur(s.end - s.start))
            }), 8)
        }

        add(tv("Websites", 13f, C.muted, true), 24)
        val w = card()
        w.addView(tv("Website history is kept by your DNS filter. In NextDNS, open Settings, then Logs, and set retention to 1 week.", 14f, C.muted))
        add(w, 8)
        add(btn("Open NextDNS logs", 1) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.nextdns.io")))
        }, 12)
    }

    // ================= PIN prompt =================

    private fun askPin(onOk: () -> Unit) {
        val field = pinField("PIN")
        val holder = LinearLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(field, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        AlertDialog.Builder(this)
            .setTitle("Enter PIN")
            .setView(holder)
            .setPositiveButton("OK") { _, _ ->
                when (val r = Policy.checkPin(this, field.text.toString())) {
                    0 -> onOk()
                    -1 -> toast("Wrong PIN")
                    else -> toast("Too many tries. Wait $r seconds.")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ================= UI building blocks =================

    private fun header(title: String, sub: String? = null, back: Boolean = false) {
        if (back) {
            val b = tv("‹  Back", 16f, C.muted).apply { setPadding(0, dp(8), dp(16), dp(8)) }
            pressable(b) { render() }
            add(b, 0)
        }
        add(tv(title, 30f, C.ink, true), if (back) 4 else 12)
        if (sub != null) add(tv(sub, 15f, C.muted), 4)
    }

    private fun step(n: Int, text: String, extra: View? = null) {
        val c = card()
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val badge = tv("$n", 14f, C.green, true).apply {
            gravity = Gravity.CENTER
            background = shape(C.greenTint, 14)
        }
        line.addView(badge, LinearLayout.LayoutParams(dp(28), dp(28)))
        line.addView(tv(text, 15f, C.ink).apply { setPadding(dp(12), dp(3), 0, 0) },
            LinearLayout.LayoutParams(0, WRAP, 1f))
        c.addView(line)
        if (extra != null) c.addView(extra, lp(12))
        add(c, 10)
    }

    private fun row(title: String, sub: String?, titleColor: Int = C.ink, onClick: () -> Unit): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv(title, 16f, titleColor, true))
            if (sub != null) addView(tv(sub, 13f, C.muted))
        }
        r.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        r.addView(tv("›", 22f, C.muted))
        pressable(r, onClick)
        return r
    }

    private fun switchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(12))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv(title, 16f, C.ink, true))
            if (sub != null) addView(tv(sub, 13f, C.muted))
        }
        r.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        r.addView(Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, on -> onChange(on) }
        })
        return r
    }

    private fun logRow(time: String, app: String, duration: String): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        r.addView(tv(time, 13f, C.muted), LinearLayout.LayoutParams(dp(52), WRAP))
        r.addView(tv(app, 15f, C.ink, true), LinearLayout.LayoutParams(0, WRAP, 1f))
        r.addView(tv(duration, 13f, C.muted))
        return r
    }

    private fun group(rows: List<View>): LinearLayout = card(0).apply {
        rows.forEachIndexed { i, r ->
            if (i > 0) {
                addView(View(this@MainActivity).apply { setBackgroundColor(C.line) },
                    LinearLayout.LayoutParams(MATCH, 1).apply { marginStart = dp(16) })
            }
            addView(r)
        }
    }

    private fun card(pad: Int = 16, fill: Int = C.card, stroke: Int = C.line): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(fill, 20, stroke)
            setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
        }

    /** kind: 0 = filled dark, 1 = outlined, 2 = outlined red */
    private fun btn(label: String, kind: Int = 1, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 16f
            typeface = medium
            gravity = Gravity.CENTER
            minHeight = dp(52)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            when (kind) {
                0 -> { setTextColor(Color.WHITE); background = shape(C.ink, 16) }
                2 -> { setTextColor(C.red); background = shape(C.card, 16, C.line) }
                else -> { setTextColor(C.ink); background = shape(C.card, 16, C.line) }
            }
            pressable(this, onClick)
        }

    private fun pinField(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        gravity = Gravity.CENTER
        textSize = 24f
        letterSpacing = 0.3f
        setTextColor(C.ink)
        setHintTextColor(C.muted)
        background = shape(C.field, 14)
        setPadding(dp(14), dp(14), dp(14), dp(14))
    }

    private fun field(hintText: String, multi: Boolean = false, text: String = ""): EditText =
        EditText(this).apply {
            hint = hintText
            setText(text)
            textSize = 16f
            setTextColor(C.ink)
            setHintTextColor(C.muted)
            background = shape(C.field, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            if (multi) {
                minLines = 4
                gravity = Gravity.TOP
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
        }

    private fun tv(t: String, size: Float = 15f, color: Int = C.ink, bold: Boolean = false) =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            typeface = if (bold) medium else Typeface.DEFAULT
        }

    private fun shape(fill: Int, radiusDp: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != 0) setStroke(1, stroke)
    }

    private fun pressable(v: View, onClick: () -> Unit) {
        v.isClickable = true
        v.setOnClickListener { onClick() }
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.alpha = 0.6f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = 1f
            }
            false
        }
    }

    private fun lp(top: Int = 0) =
        LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

    private fun add(v: View, top: Int = 12) = root.addView(v, lp(top))

    private fun name(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun dur(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) "${m / 60}h ${m % 60}m" else if (m >= 1) "${m}m" else "<1m"
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
