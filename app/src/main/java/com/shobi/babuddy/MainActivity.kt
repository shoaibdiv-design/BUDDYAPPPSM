package com.shobi.babuddy

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var titleView: TextView
    private lateinit var backView: TextView
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView

    private enum class Screen { LOGIN, HOME, STORE }
    private var screen = Screen.LOGIN
    private var currentStoreId = 0

    // Camera
    private var cameraFile: File? = null
    private var cameraStamp: List<String> = emptyList()
    private var cameraDone: ((File?) -> Unit)? = null
    // Location permission
    private var afterPermission: (() -> Unit)? = null

    private val brand = Color.parseColor("#1F3A5F")
    private val accent = Color.parseColor("#2F80ED")
    private val green = Color.parseColor("#1E8E3E")
    private val red = Color.parseColor("#C62828")
    private val grey = Color.parseColor("#6B7280")
    private val line = Color.parseColor("#E3E7EE")

    private val periodic = object : Runnable {
        override fun run() {
            if (prefs.token.isNotEmpty()) syncNow(refresh = true)
            ui.postDelayed(this, 60_000)
        }
    }

    // ------------------------------------------------------------------ lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        buildFrame()
        if (prefs.token.isEmpty()) showLogin() else showHome()
    }

    override fun onResume() {
        super.onResume()
        ui.removeCallbacks(periodic)
        ui.postDelayed(periodic, 1_000)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(periodic)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen == Screen.STORE) showHome() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ------------------------------------------------------------------ small UI helpers
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildFrame() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(brand)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }
        backView = TextView(this).apply {
            text = "‹"
            textSize = 28f
            setTextColor(Color.WHITE)
            setPadding(dp(4), 0, dp(14), 0)
            visibility = View.GONE
            setOnClickListener { showHome() }
        }
        titleView = TextView(this).apply {
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }
        bar.addView(backView)
        bar.addView(titleView)
        scroll = ScrollView(this).apply { isFillViewport = true }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(24))
        }
        scroll.addView(body)
        root.addView(bar)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun page(title: String, back: Boolean) {
        titleView.text = title
        backView.visibility = if (back) View.VISIBLE else View.GONE
        body.removeAllViews()
        scroll.scrollTo(0, 0)
    }

    private fun text(s: String, size: Float = 15f, color: Int = Color.parseColor("#1F2937"), bold: Boolean = false,
                     parent: LinearLayout = body): TextView {
        val t = TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(2))
        }
        parent.addView(t)
        return t
    }

    private fun card(parent: LinearLayout = body): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), line)
            }
        }
        parent.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        return c
    }

    private fun button(label: String, primary: Boolean = true, color: Int = accent, parent: LinearLayout = body,
                       onClick: () -> Unit): Button {
        val b = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setTextColor(if (primary) Color.WHITE else color)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                if (primary) setColor(color) else { setColor(Color.WHITE); setStroke(dp(1), color) }
            }
            setOnClickListener { onClick() }
        }
        parent.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply {
            topMargin = dp(8)
        })
        return b
    }

    private fun input(hint: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT,
                      parent: LinearLayout = body): EditText {
        val e = EditText(this).apply {
            this.hint = hint
            setText(value)
            inputType = type
            textSize = 16f
            setSingleLine(type != (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        }
        parent.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return e
    }

    private fun chip(label: String, color: Int, parent: LinearLayout): TextView {
        val t = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(color)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), color)
            }
        }
        parent.addView(t)
        return t
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun alert(title: String, msg: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()
    }

    private fun confirm(title: String, msg: String, yes: String, action: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton(yes) { _, _ -> action() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun bg(work: () -> Unit) = io.execute(work)
    private fun onUi(r: () -> Unit) = ui.post(r)

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private fun clock(ms: Long): String = SimpleDateFormat("hh:mm a", Locale.US).format(Date(ms))
    private fun stampTime(): String = SimpleDateFormat("dd-MM-yyyy hh:mm:ss a", Locale.US).format(Date())

    /** Odoo sends UTC "yyyy-MM-dd HH:mm:ss"; shown in the phone's time. */
    private fun odooClock(s: String): String = try {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        clock(f.parse(s)!!.time)
    } catch (e: Exception) { "" }

    // ------------------------------------------------------------------ login
    private fun showLogin(message: String = "") {
        screen = Screen.LOGIN
        page("BA Buddy", back = false)
        text("Log in", 22f, bold = true)
        text("Use the username and PIN your manager gave you.", 14f, grey)
        if (message.isNotEmpty()) text(message, 14f, red)
        val c = card()
        text("Server address", 13f, grey, parent = c)
        val server = input("e.g. 182.180.81.170:8069", prefs.serverUrl, parent = c)
        text("Database (leave empty if only one)", 13f, grey, parent = c)
        val db = input("e.g. psm", prefs.dbName, parent = c)
        text("Username", 13f, grey, parent = c)
        val user = input("Username", prefs.username, parent = c)
        text("PIN", 13f, grey, parent = c)
        val pin = input("PIN", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, parent = c)
        val err = text("", 14f, red)
        lateinit var go: Button
        go = button("Log in") {
            val url = Api.normalizeUrl(server.text.toString())
            if (url.isEmpty() || user.text.isBlank() || pin.text.isBlank()) {
                err.text = "Fill in the server, username and PIN."
                return@button
            }
            if (url != prefs.serverUrl || db.text.toString().trim() != prefs.dbName) prefs.sessionCookie = ""
            prefs.serverUrl = url
            prefs.dbName = db.text.toString()
            prefs.username = user.text.toString().trim()
            go.isEnabled = false
            go.text = "Logging in…"
            val req = JSONObject().put("login", prefs.username).put("pin", pin.text.toString())
                .put("device", Build.MANUFACTURER + " " + Build.MODEL)
            bg {
                try {
                    val res = Api.post(prefs, Api.LOGIN, req)
                    prefs.token = res.getString("token")
                    saveProfile(res)
                    onUi { showHome() }
                } catch (e: ApiException) {
                    onUi { err.text = e.message; go.isEnabled = true; go.text = "Log in" }
                } catch (e: IOException) {
                    onUi { err.text = "Could not reach the server. Check the address and your internet."; go.isEnabled = true; go.text = "Log in" }
                }
            }
        }
    }

    private fun saveProfile(res: JSONObject) {
        res.remove("ok")
        res.remove("token")
        prefs.profileJson = res.toString()
    }

    private fun loggedOut(msg: String) {
        prefs.logout()
        showLogin(msg)
    }

    // ------------------------------------------------------------------ state helpers
    private fun dayStarted(): Boolean =
        prefs.localDayStart > 0 || prefs.profile().optJSONObject("day")?.optBoolean("started") == true

    private fun dayEnded(): Boolean =
        prefs.localDayEnd > 0 || prefs.profile().optJSONObject("day")?.optBoolean("ended") == true

    private fun stores(): List<JSONObject> {
        val arr = prefs.profile().optJSONArray("stores") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private fun store(id: Int): JSONObject? = stores().firstOrNull { it.optInt("id") == id }

    /** (status, visit uid): what this phone did today wins over the last Odoo profile. */
    private fun visitState(s: JSONObject): Pair<String, String> {
        val local = prefs.visits().optJSONObject(s.optInt("id").toString())
        return if (local != null) local.optString("status") to local.optString("uid")
        else s.optString("status", "pending") to s.optString("visit_uid")
    }

    private fun products(): List<JSONObject> {
        val arr = prefs.profile().optJSONArray("products") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    // ------------------------------------------------------------------ home
    private fun showHome() {
        screen = Screen.HOME
        prefs.rollDay(today())
        val p = prefs.profile()
        val emp = p.optJSONObject("employee") ?: JSONObject()
        page(p.optJSONObject("company")?.optString("name")?.ifEmpty { null } ?: "BA Buddy", back = false)

        val head = card()
        text(emp.optString("name"), 20f, bold = true, parent = head)
        text(listOf(emp.optString("job"), SimpleDateFormat("EEE dd MMM yyyy", Locale.US).format(Date()))
            .filter { it.isNotBlank() }.joinToString(" · "), 14f, grey, parent = head)

        // Attendance
        val day = card()
        text("Attendance", 13f, grey, parent = day)
        val serverDay = p.optJSONObject("day") ?: JSONObject()
        when {
            dayEnded() -> {
                val t = if (prefs.localDayEnd > 0) clock(prefs.localDayEnd) else odooClock(serverDay.optString("end_time"))
                text("Day ended $t", 18f, green, true, day)
            }
            dayStarted() -> {
                val t = if (prefs.localDayStart > 0) clock(prefs.localDayStart) else odooClock(serverDay.optString("start_time"))
                text("Day started $t", 18f, green, true, day)
                button("Day end", primary = false, color = red, parent = day) { dayEnd() }
            }
            else -> {
                text("Not started", 18f, bold = true, parent = day)
                button("☀  Day start (selfie + location)", parent = day) { dayStart() }
            }
        }

        // This month's target
        p.optJSONObject("target")?.let { t ->
            val tc = card()
            text("My target this month", 13f, grey, parent = tc)
            val tq = t.optDouble("qty")
            val dq = t.optDouble("done_qty")
            if (tq > 0) {
                val pct = (100 * dq / tq).toInt()
                text("${fmtQty(dq)} / ${fmtQty(tq)} pcs  ·  $pct%", 18f, if (pct >= 100) green else brand, true, tc)
                val bar = LinearLayout(this).apply {
                    background = GradientDrawable().apply { setColor(line); cornerRadius = dp(5).toFloat() }
                }
                val fill = View(this).apply {
                    background = GradientDrawable().apply { setColor(if (pct >= 100) green else accent); cornerRadius = dp(5).toFloat() }
                }
                bar.addView(fill, LinearLayout.LayoutParams(0, dp(10), pct.coerceIn(1, 100).toFloat()))
                bar.addView(View(this), LinearLayout.LayoutParams(0, dp(10), (100 - pct.coerceIn(1, 100)).toFloat().coerceAtLeast(0.001f)))
                tc.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)).apply { topMargin = dp(6) })
            }
            val ta = t.optDouble("amount")
            if (ta > 0) text("Value: Rs. " + String.format(Locale.US, "%,.0f", t.optDouble("done_amount")) +
                    " / " + String.format(Locale.US, "%,.0f", ta), 14f, grey, parent = tc)
            text("Sales count once they reach Odoo.", 12f, grey, parent = tc)
        }

        // Stores
        val list = stores()
        val done = list.count { visitState(it).first == "done" }
        text("My stores today  ·  $done / ${list.size} done", 16f, bold = true).setPadding(0, dp(10), 0, dp(4))
        if (list.isEmpty()) text("No store is assigned to you today.", 14f, grey)
        for (s in list) {
            val c = card()
            val (status, _) = visitState(s)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            c.addView(row)
            val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            text(s.optString("name"), 16f, bold = true, parent = names)
            text(listOf(s.optString("code"), s.optString("address")).filter { it.isNotBlank() }.joinToString(" · "),
                13f, grey, parent = names)
            when (status) {
                "done" -> chip("Done", green, row)
                "in_store" -> chip("In store", accent, row)
                else -> chip("Pending", grey, row)
            }
            c.setOnClickListener { showStore(s.optInt("id")) }
        }

        // Sync
        val waiting = prefs.queue().length()
        val sc = card()
        text(if (waiting == 0) "✓ Everything is sent to Odoo" else "$waiting item(s) waiting to be sent",
            14f, if (waiting == 0) green else red, parent = sc)
        if (prefs.lastSyncError.isNotEmpty()) text("Last problem: " + prefs.lastSyncError, 13f, red, parent = sc)
        button("Sync now", primary = false, parent = sc) { syncNow(refresh = true, toastResult = true) }

        button("Log out", primary = false, color = grey) {
            if (prefs.queue().length() > 0) {
                alert("Not sent yet", "Some items are still waiting to be sent. Connect to the internet and tap Sync now first.")
            } else confirm("Log out", "Log out of BA Buddy?", "Log out") {
                bg {
                    try { Api.post(prefs, Api.LOGOUT, JSONObject()) } catch (e: Exception) { }
                    onUi { loggedOut("") }
                }
            }
        }
        askLocationPermission(null)
    }

    // ------------------------------------------------------------------ attendance
    private fun dayStart() {
        withLocation("Day start") { loc ->
            val emp = prefs.profile().optJSONObject("employee")?.optString("name") ?: ""
            takePhoto(front = true, stamp = listOf("Day start · $emp", stampTime(), coords(loc))) { file ->
                if (file == null) return@takePhoto
                val ts = System.currentTimeMillis()
                prefs.enqueue(action(Api.DAY_START, "Day start", JSONObject().put("ts", ts)
                    .put("lat", loc.latitude).put("lng", loc.longitude).put("acc", loc.accuracy.toDouble()), file, "photo"))
                prefs.localDayStart = ts
                toast("Day started")
                showHome()
                syncNow(refresh = true)
            }
        }
    }

    private fun dayEnd() {
        val open = stores().filter { visitState(it).first == "in_store" }.map { it.optString("name") }
        val msg = if (open.isEmpty()) "End your working day now?"
        else "You are still checked in at: ${open.joinToString()}. End your day anyway?"
        confirm("Day end", msg, "Day end") {
            withLocation("Day end") { loc ->
                val ts = System.currentTimeMillis()
                prefs.enqueue(action(Api.DAY_END, "Day end", JSONObject().put("ts", ts)
                    .put("lat", loc.latitude).put("lng", loc.longitude).put("acc", loc.accuracy.toDouble())))
                prefs.localDayEnd = ts
                toast("Day ended")
                showHome()
                syncNow(refresh = true)
            }
        }
    }

    private fun action(path: String, label: String, body: JSONObject, file: File? = null, field: String = ""): JSONObject {
        val a = JSONObject().put("uid", UUID.randomUUID().toString()).put("path", path).put("label", label).put("body", body)
        if (file != null) a.put("file", file.absolutePath).put("file_field", field)
        return a
    }

    private fun coords(loc: Location?): String =
        if (loc == null) "Location not available"
        else String.format(Locale.US, "%.6f, %.6f  ±%d m", loc.latitude, loc.longitude, loc.accuracy.toInt())

    // ------------------------------------------------------------------ store
    private fun showStore(storeId: Int) {
        val s = store(storeId) ?: return showHome()
        screen = Screen.STORE
        currentStoreId = storeId
        page(s.optString("name"), back = true)
        val (status, visitUid) = visitState(s)
        val radius = s.optInt("radius", 150)
        val hasLoc = s.optDouble("lat", 0.0) != 0.0 || s.optDouble("lng", 0.0) != 0.0

        val head = card()
        text(s.optString("name"), 18f, bold = true, parent = head)
        text(listOf(s.optString("code"), s.optString("address")).filter { it.isNotBlank() }.joinToString(" · "),
            13f, grey, parent = head)
        text(if (hasLoc) "Check in is allowed within $radius m of the store."
             else "Store location is not set yet: your first check-in sets it.", 13f, grey, parent = head)

        when (status) {
            "in_store" -> salesSection(s, visitUid)
            "done" -> {
                val c = card()
                text("✓ Visit done", 18f, green, true, c)
                text("Sales were sent with the check-out.", 14f, grey, parent = c)
                button("📷  Share a photo", parent = c) { sharePhoto(s, visitUid) }
                button("Visit again (new check-in)", primary = false, parent = c) { checkIn(s) }
            }
            else -> {
                if (!dayStarted()) text("Start your day on the home screen before checking in.", 14f, red)
                button("📍  Check in (location + selfie)") { checkIn(s) }
            }
        }
    }

    private fun checkIn(s: JSONObject) {
        if (!dayStarted()) {
            alert("Day not started", "Start your day first (home screen › Day start).")
            return
        }
        if (dayEnded()) {
            alert("Day ended", "Your day is already ended.")
            return
        }
        withLocation("Check in") { loc ->
            val lat = s.optDouble("lat", 0.0)
            val lng = s.optDouble("lng", 0.0)
            val radius = s.optInt("radius", 150)
            if (lat != 0.0 || lng != 0.0) {
                val d = FloatArray(1)
                Location.distanceBetween(loc.latitude, loc.longitude, lat, lng, d)
                if (d[0] > radius) {
                    alert("Too far from the store", "You are ${d[0].toInt()} m from ${s.optString("name")}. " +
                            "Check in is allowed within $radius m. Go to the store and try again.")
                    return@withLocation
                }
            }
            val needSelfie = prefs.profile().optJSONObject("settings")?.optBoolean("checkin_selfie", true) ?: true
            val go: (File?) -> Unit = { file -> sendCheckIn(s, loc, file) }
            if (needSelfie) {
                takePhoto(front = true, stamp = listOf("Check in · " + s.optString("name"), stampTime(), coords(loc))) { f ->
                    if (f != null) go(f)
                }
            } else go(null)
        }
    }

    private fun sendCheckIn(s: JSONObject, loc: Location, file: File?) {
        val storeId = s.optInt("id")
        val uid = UUID.randomUUID().toString()
        val bodyJson = JSONObject().put("uid", uid).put("store_id", storeId).put("ts", System.currentTimeMillis())
            .put("lat", loc.latitude).put("lng", loc.longitude).put("acc", loc.accuracy.toDouble())
        toast("Checking in…")
        bg {
            val live = JSONObject(bodyJson.toString()).put("live", true)
            if (file != null) live.put("photo", android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP))
            try {
                Api.post(prefs, Api.CHECKIN, live)
                file?.delete()
                prefs.setVisit(storeId, uid, "in_store")
                onUi { toast("Checked in"); showStore(storeId) }
            } catch (e: IOException) {
                // No signal: keep it and send later (Odoo marks it as sent offline).
                prefs.enqueue(action(Api.CHECKIN, "Check in " + s.optString("name"), bodyJson.put("live", false), file, "photo"))
                prefs.setVisit(storeId, uid, "in_store")
                onUi { toast("No signal: check-in saved, it will be sent later."); showStore(storeId) }
            } catch (e: ApiException) {
                file?.delete()
                onUi {
                    if (e.httpCode == 401) loggedOut("Please log in again.")
                    else alert("Check in not accepted", e.message ?: "")
                }
            }
        }
    }

    // ------------------------------------------------------------------ daily sales
    private fun salesSection(s: JSONObject, visitUid: String) {
        val storeId = s.optInt("id")
        val c = card()
        text("Today's sales", 17f, bold = true, parent = c)
        text("Tap + Add product, choose the product and enter the pieces sold.", 13f, grey, parent = c)
        val lines = prefs.cart(visitUid)
        var total = 0.0
        if (lines.length() == 0) text("No sales entered yet.", 14f, grey, parent = c)
        for (i in 0 until lines.length()) {
            val l = lines.getJSONObject(i)
            total += l.optDouble("qty")
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val name = TextView(this).apply { text = l.optString("name"); textSize = 15f; setTextColor(Color.BLACK) }
            row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val qty = TextView(this).apply {
                text = fmtQty(l.optDouble("qty")) + " pcs"
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(10), 0, dp(10), 0)
            }
            row.addView(qty)
            val del = TextView(this).apply { text = "✕"; textSize = 18f; setTextColor(red); setPadding(dp(8), 0, dp(4), 0) }
            row.addView(del)
            val pid = l.optInt("product_id")
            row.setOnClickListener { askQty(visitUid, pid, l.optString("name"), l.optDouble("qty")) { showStore(storeId) } }
            del.setOnClickListener {
                confirm("Remove", "Remove ${l.optString("name")}?", "Remove") {
                    setLine(visitUid, pid, l.optString("name"), 0.0)
                    showStore(storeId)
                }
            }
            c.addView(row)
            c.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        }
        if (lines.length() > 0) text("Total: ${fmtQty(total)} pcs", 16f, brand, true, c)
        button("+  Add product", parent = c) { pickProduct(visitUid) { showStore(storeId) } }

        val nc = card()
        text("Note (optional)", 13f, grey, parent = nc)
        val note = input("Anything the office should know", "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, nc)
        button("📷  Share a photo", primary = false) { sharePhoto(s, visitUid) }
        button("Check out and send sales", color = green) {
            val cart = prefs.cart(visitUid)
            val send = {
                val out = JSONArray()
                for (i in 0 until cart.length()) {
                    val l = cart.getJSONObject(i)
                    out.put(JSONObject().put("product_id", l.optInt("product_id")).put("qty", l.optDouble("qty")))
                }
                prefs.enqueue(action(Api.CHECKOUT, "Check out " + s.optString("name"), JSONObject()
                    .put("visit_uid", visitUid).put("ts", System.currentTimeMillis())
                    .put("lines", out).put("note", note.text.toString())))
                prefs.setVisit(storeId, visitUid, "done")
                prefs.dropCart(visitUid)
                toast("Checked out. Sales are being sent.")
                syncNow(refresh = true)
                showHome()
            }
            if (cart.length() == 0) confirm("No sales", "No sales are entered. Check out anyway?", "Check out") { send() }
            else confirm("Check out", "Send ${cart.length()} product line(s) and check out?", "Check out") { send() }
        }
    }

    private fun fmtQty(q: Double): String = if (q == Math.floor(q)) q.toLong().toString() else q.toString()

    private fun setLine(visitUid: String, productId: Int, name: String, qty: Double) {
        val cart = prefs.cart(visitUid)
        val out = JSONArray()
        var found = false
        for (i in 0 until cart.length()) {
            val l = cart.getJSONObject(i)
            if (l.optInt("product_id") == productId) {
                found = true
                if (qty > 0) out.put(l.put("qty", qty))
            } else out.put(l)
        }
        if (!found && qty > 0) out.put(JSONObject().put("product_id", productId).put("name", name).put("qty", qty))
        prefs.saveCart(visitUid, out)
    }

    /** Searchable product list (the products chosen in Odoo). */
    private fun pickProduct(visitUid: String, after: () -> Unit) {
        val all = products()
        if (all.isEmpty()) {
            alert("No products", "No products are set for BA sales in Odoo yet. Ask your manager " +
                    "(BA Buddy › Configuration › Settings).")
            return
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
        val search = EditText(this).apply { hint = "Search name, code or barcode"; setSingleLine(true) }
        box.addView(search)
        val listView = ListView(this)
        box.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(380)))
        var shown = all
        fun label(p: JSONObject) = p.optString("name") + "\n" +
                listOf(p.optString("categ"), "Rs. " + String.format(Locale.US, "%,.0f", p.optDouble("price")))
                    .filter { it.isNotBlank() }.joinToString(" · ")
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map { label(it) }.toMutableList())
        listView.adapter = adapter
        val dlg = AlertDialog.Builder(this).setTitle("Add product").setView(box).setNegativeButton("Close", null).show()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                val q = e.toString().trim().lowercase(Locale.ROOT)
                shown = if (q.isEmpty()) all else all.filter {
                    it.optString("name").lowercase(Locale.ROOT).contains(q) ||
                            it.optString("code").lowercase(Locale.ROOT).contains(q) ||
                            it.optString("barcode") == q
                }
                adapter.clear()
                adapter.addAll(shown.map { label(it) })
            }
        })
        listView.setOnItemClickListener { _, _, pos, _ ->
            val p = shown[pos]
            dlg.dismiss()
            val cart = prefs.cart(visitUid)
            var current = 0.0
            for (i in 0 until cart.length()) if (cart.getJSONObject(i).optInt("product_id") == p.optInt("id")) current = cart.getJSONObject(i).optDouble("qty")
            askQty(visitUid, p.optInt("id"), p.optString("name"), current, after)
        }
    }

    private fun askQty(visitUid: String, productId: Int, name: String, current: Double, after: () -> Unit) {
        val e = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Pieces sold"
            if (current > 0) setText(fmtQty(current))
            setSelectAllOnFocus(true)
        }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        AlertDialog.Builder(this).setTitle(name).setMessage("Pieces sold today").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val q = e.text.toString().toDoubleOrNull() ?: 0.0
                setLine(visitUid, productId, name, q)
                after()
            }
            .setNegativeButton("Cancel", null).show()
        e.requestFocus()
    }

    // ------------------------------------------------------------------ photos
    private fun sharePhoto(s: JSONObject, visitUid: String) {
        val kinds = arrayOf("Shelf", "Display", "Competitor", "Stock", "Other")
        AlertDialog.Builder(this).setTitle("What is the photo of?").setItems(kinds) { _, which ->
            val kind = kinds[which].lowercase(Locale.ROOT)
            val note = EditText(this).apply { hint = "Note (optional)" }
            val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            AlertDialog.Builder(this).setTitle(kinds[which] + " photo").setView(box)
                .setPositiveButton("Open camera") { _, _ ->
                    withLocationOrNull("Photo", false) { loc ->
                        takePhoto(front = false, stamp = listOf(s.optString("name") + " · " + kinds[which], stampTime(), coords(loc))) { f ->
                            if (f == null) return@takePhoto
                            val b = JSONObject().put("uid", UUID.randomUUID().toString()).put("visit_uid", visitUid)
                                .put("store_id", s.optInt("id")).put("ts", System.currentTimeMillis())
                                .put("kind", kind).put("note", note.text.toString())
                                .put("lat", loc?.latitude ?: 0.0).put("lng", loc?.longitude ?: 0.0)
                            val a = action(Api.PHOTO, "Photo " + s.optString("name"), b, f, "image")
                            a.put("uid", b.getString("uid"))
                            prefs.enqueue(a)
                            toast("Photo saved. Sending…")
                            syncNow(refresh = false)
                        }
                    }
                }
                .setNegativeButton("Cancel", null).show()
        }.show()
    }

    private fun takePhoto(front: Boolean, stamp: List<String>, done: (File?) -> Unit) {
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "cap_" + System.currentTimeMillis() + ".jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (front) {
                putExtra("android.intent.extras.CAMERA_FACING", 1)
                putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            }
        }
        cameraFile = f
        cameraStamp = stamp
        cameraDone = done
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_CAMERA)
        } catch (e: Exception) {
            cameraDone = null
            alert("Camera", "The camera could not be opened.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_CAMERA) return
        val src = cameraFile
        val done = cameraDone ?: return
        cameraDone = null
        if (resultCode != RESULT_OK || src == null || !src.exists() || src.length() == 0L) {
            done(null)
            return
        }
        val dest = File(File(filesDir, "photos"), UUID.randomUUID().toString() + ".jpg")
        val stamp = cameraStamp
        toast("Saving photo…")
        bg {
            val ok = Photos.process(src, dest, stamp)
            onUi {
                if (ok) done(dest) else { alert("Photo", "The photo could not be saved. Try again."); done(null) }
            }
        }
    }

    // ------------------------------------------------------------------ location
    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun askLocationPermission(then: (() -> Unit)?) {
        if (hasLocation()) { then?.invoke(); return }
        afterPermission = then
        requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) {
            val next = afterPermission
            afterPermission = null
            if (hasLocation()) next?.invoke()
            else if (next != null) alert("Location needed", "BA Buddy needs your location for attendance and store check-in. " +
                    "Allow it in Settings › Apps › BA Buddy › Permissions.")
        }
    }

    /** Fresh GPS position (up to 25 seconds). required=false still continues without a fix. */
    private fun withLocation(what: String, required: Boolean = true, then: (Location) -> Unit) {
        withLocationOrNull(what, required) { loc -> if (loc != null) then(loc) }
    }

    private fun withLocationOrNull(what: String, required: Boolean, then: (Location?) -> Unit) {
        askLocationPermission {
            toast("Getting your location…")
            val client = LocationServices.getFusedLocationProviderClient(this)
            val cts = CancellationTokenSource()
            var finished = false
            val finish: (Location?) -> Unit = { loc ->
                if (!finished) {
                    finished = true
                    if (loc == null && required) {
                        alert(what, "Your location could not be found. Turn on GPS (Location) and try again in the open.")
                    } else then(loc)
                }
            }
            ui.postDelayed({ if (!finished) { cts.cancel(); finish(null) } }, 25_000)
            try {
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                    .addOnSuccessListener { loc -> finish(loc) }
                    .addOnFailureListener { finish(null) }
            } catch (e: SecurityException) {
                finish(null)
            }
        }
    }

    // ------------------------------------------------------------------ sync
    private fun syncNow(refresh: Boolean, toastResult: Boolean = false) {
        if (prefs.token.isEmpty()) return
        bg {
            val r = Sync.run(this, prefs)
            if (r.loggedOut) {
                onUi { loggedOut("Your login has ended. Please log in again.") }
                return@bg
            }
            var err = ""
            if (refresh) {
                try {
                    saveProfile(Api.post(prefs, Api.PROFILE, JSONObject()))
                } catch (e: ApiException) {
                    if (e.httpCode == 401) { onUi { loggedOut("Please log in again.") }; return@bg }
                    err = e.message ?: ""
                } catch (e: IOException) {
                    err = "No internet connection."
                }
            }
            onUi {
                if (toastResult) toast(if (err.isNotEmpty()) err else if (r.waiting == 0) "Everything is sent" else "${r.waiting} item(s) still waiting")
                if (screen == Screen.HOME) showHome()
            }
        }
    }

    companion object {
        private const val REQ_CAMERA = 41
        private const val REQ_LOCATION = 42
    }
}
