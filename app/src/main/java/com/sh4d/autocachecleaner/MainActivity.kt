package com.sh4d.autocachecleaner

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.text.DateFormat
import kotlin.concurrent.thread
import java.util.Date

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var content: FrameLayout
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var line: ProgressLine
    private val tabs = listOf("Home", "Settings", "Apps", "Scanner", "Log")
    private val tabViews = mutableListOf<TextView>()
    private var tab = 0
    private var mode: Mode? = null // null while checking
    private val binderListener = Shizuku.OnBinderReceivedListener { refreshMode() }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshMode() }
    private var onJob: (JobState) -> Unit = {}
    private var apps: List<AppInfo> = emptyList()
    private data class AppInfo(val pkg: String, val system: Boolean, val kb: Long)
    private var selected = mutableSetOf<String>()

    private val observer: (JobState) -> Unit = { s ->
        statusTitle.text = s.title
        statusTitle.setTextColor(if (s.phase == Phase.FAILED) Palette.error else Palette.ink)
        statusDetail.text = s.detail
        line.phase = s.phase
        onJob(s)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        window.statusBarColor = Palette.bg
        window.navigationBarColor = Palette.bg

        val root = column().apply {
            setBackgroundColor(Palette.bg)
            fitsSystemWindows = true
            setPadding(dp(16), 0, dp(16), dp(10))
        }
        root.addView(text("Auto Cache Cleaner", 21f, serif = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(10)) })

        val status = column().apply { background = shape(Palette.surface, 18, Palette.rim); setOnClickListener { Jobs.dismiss() } }
        statusTitle = text("Ready", 14f)
        statusDetail = text("", 12f, Palette.mute)
        line = ProgressLine(this)
        status.addView(column().apply { setPadding(dp(16), dp(9), dp(16), dp(8)); addView(statusTitle); addView(statusDetail) })
        status.addView(line, lp(h = dp(3)))
        root.addView(status)

        content = FrameLayout(this)
        root.addView(content, lp(h = 0, weight = 1f, top = dp(8)))

        val nav = row().apply { background = shape(Palette.surface, 26, Palette.rim); setPadding(dp(6), dp(6), dp(6), dp(6)) }
        tabs.forEachIndexed { i, name ->
            val t = text(name, 12f, Palette.mute).apply {
                gravity = Gravity.CENTER
                minHeight = dp(46)
                setOnClickListener { show(i) }
                pressable()
            }
            tabViews += t
            nav.addView(t, lp(0, weight = 1f))
        }
        root.addView(nav, lp(top = dp(8)))
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (store.long("defer_since") == 0L) Alarms.arm(this) // keep a pending retry
        show(savedInstanceState?.getInt("tab") ?: 0)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        refreshMode()
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("tab", tab) }
    override fun onStart() { super.onStart(); Jobs.observe(observer) }
    override fun onStop() { Jobs.remove(observer); super.onStop() }

    /** Superuser may have been granted in another app: check again when we come back. */
    override fun onRestart() { super.onRestart(); refreshMode(); show(tab) }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private fun refreshMode() {
        thread {
            val found = Access.detect()
            // with root or Shizuku the usage permission can be granted without a settings visit
            if (found != Mode.NORMAL && !usageAllowed()) {
                runCatching { Access.run(applicationContext, found, listOf("appops", "set", packageName, "GET_USAGE_STATS", "allow")) }
            }
            runOnUiThread {
                if (found != mode && !isDestroyed) {
                    mode = found
                    if (tab == 0 || tab == 2) show(tab)
                }
            }
        }
    }

    private fun useShizuku() {
        when {
            !Access.shizukuRunning() -> toast("Start the Shizuku app first")
            !Access.shizukuAllowed() -> Shizuku.requestPermission(3)
            else -> refreshMode()
        }
    }

    /** Normal mode needs All files access; root and Shizuku do not. */
    private fun needsFiles() = mode == Mode.NORMAL && !Environment.isExternalStorageManager()

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { toast("This phone does not offer that screen") }
    }
    private fun appUri(pkg: String = packageName) = Uri.fromParts("package", pkg, null)
    private fun askFiles() = open(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, appUri()))

    /** Android's own dialog that clears every app's cache. The user confirms it. */
    private fun clearAppCaches() {
        if (!Environment.isExternalStorageManager()) { askFiles(); return }
        runCatching { startActivityForResult(Intent(StorageManager.ACTION_CLEAR_APP_CACHE), 2) }
            .onFailure { toast("This phone does not support clearing all caches") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 2) return
        toast(if (resultCode == RESULT_OK) "App caches cleared" else "App caches not cleared")
        store.log(if (resultCode == RESULT_OK) "App caches cleared" else "App cache clear cancelled")
        apps = emptyList()
    }

    private fun usageAllowed() = getSystemService(AppOpsManager::class.java)
        .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED

    private fun readApps(): List<AppInfo> {
        val stats = getSystemService(StorageStatsManager::class.java)
        return packageManager.getInstalledApplications(0).mapNotNull { a ->
            runCatching {
                val s = stats.queryStatsForPackage(a.storageUuid, a.packageName, Process.myUserHandle())
                AppInfo(a.packageName, a.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0, s.cacheBytes / 1024)
            }.getOrNull()
        }.sortedByDescending { it.kb }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun busyToast() = toast("Another task is running")

    private fun show(index: Int) {
        tab = index
        onJob = {}
        tabViews.forEachIndexed { i, t ->
            t.setTextColor(if (i == index) Palette.onMint else Palette.mute)
            t.background = if (i == index) shape(Palette.mint, 20) else null
        }
        val view = when (index) { 0 -> home(); 1 -> settings(); 2 -> appsTab(); 3 -> scanner(); else -> logTab() }
        content.removeAllViews()
        content.addView(view)
        view.alpha = 0f
        view.translationY = dp(18).toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(DecelerateInterpolator()).start()
        onJob(Jobs.state)
    }

    private fun page(vararg children: View) = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(column().apply { children.forEachIndexed { i, c -> addView(c, lp(top = if (i == 0) 0 else dp(12))) } })
    }

    private fun stat(label: String, value: Long, format: (Long) -> String) = card().apply {
        val number = text(format(0), 21f, serif = true)
        addView(number)
        addView(text(label, 12f, Palette.mute))
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            addUpdateListener { number.text = format((value * (it.animatedValue as Float)).toLong()) }
        }.start()
    }

    private fun home(): View {
        val plant = PlantView(this)
        val clean = ShineButton(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Palette.onMint)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = shape(Palette.mint, 99)
            isClickable = true
            isFocusable = true
            setOnClickListener { if (needsFiles()) askFiles() else if (!startClean(this@MainActivity, store, false) { if (tab == 0) show(0) }) busyToast() }
            pressable()
        }
        val hero = card().apply {
            addView(row().apply {
                addView(column().apply {
                    addView(text("Keep your phone fresh", 27f, serif = true))
                    addView(text("Clear app caches and junk files, by button or timer.", 13f, Palette.mute), lp(top = dp(8)))
                }, lp(0, weight = 1f))
                addView(plant, lp(dp(130), dp(145)))
            })
            addView(clean, lp(h = dp(54), top = dp(12)))
            if (mode == Mode.NORMAL) {
                addView(button("Clear all app caches", false) { clearAppCaches() }, lp(top = dp(8)))
                if (needsFiles()) addView(button("Allow All files access", false) { askFiles() }, lp(top = dp(8)))
            }
        }
        val access = card("Access: ${mode?.label ?: "checking..."}").apply {
            val about = when (mode) {
                Mode.ROOT -> "Full cleaning. Protected apps are respected."
                Mode.SHIZUKU -> "Clears all app caches without root."
                Mode.NORMAL -> "Junk files only. Grant superuser or use Shizuku for app caches."
                null -> ""
            }
            addView(text(about, 12.5f, Palette.mute))
            if (mode == Mode.NORMAL) {
                addView(row().apply {
                    addView(button("Check root", false) { refreshMode() }, lp(0, weight = 1f))
                    addView(button("Use Shizuku", false) { useShizuku() }, lp(0, weight = 1f).apply { marginStart = dp(8) })
                }, lp(top = dp(10)))
            }
        }
        val next = store.long("next")
        val auto = card().apply {
            addView(toggle(
                "Auto clean",
                if (store.flag("enabled") && next > 0) "Next clean " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(next))
                else "Off. Turn on to clean on a timer.", store.flag("enabled")
            ) { store.setFlag("enabled", it); Alarms.arm(this@MainActivity); show(0) })
        }
        fun pair(a: View, b: View) = row().apply {
            addView(a, lp(0, weight = 1f))
            addView(b, lp(0, weight = 1f).apply { marginStart = dp(10) })
        }
        onJob = { s ->
            plant.busy = s.phase == Phase.RUNNING
            clean.isEnabled = s.phase != Phase.RUNNING
            clean.alpha = if (clean.isEnabled) 1f else 0.7f
            clean.text = if (s.phase == Phase.RUNNING) "Please wait..." else "Clean junk now  →"
        }
        return page(
            hero, access, auto,
            pair(stat("Total freed", store.long("total_kb"), ::human), stat("Cleans so far", store.long("runs")) { "$it" }),
            pair(stat("Last clean", store.long("last_kb"), ::human), stat("Free space", Environment.getDataDirectory().usableSpace / 1024, ::human))
        )
    }

    private fun settings(): View {
        fun flags(title: String, vararg items: Triple<String, String, String>) = card(title).apply {
            items.forEach { (key, name, sub) ->
                addView(toggle(name, sub, store.flag(key)) { store.setFlag(key, it) })
            }
        }
        val schedule = card("Schedule").apply {
            addView(row().apply {
                addView(button("At set times", store.daily) { store.daily = true; Alarms.arm(this@MainActivity); show(1) }, lp(0, weight = 1f))
                addView(button("Every N hours", !store.daily) { store.daily = false; Alarms.arm(this@MainActivity); show(1) }, lp(0, weight = 1f).apply { marginStart = dp(8) })
            }, lp(top = dp(10)))
            if (store.daily) {
                store.times.forEach { t ->
                    addView(button("$t    ✕", false) {
                        if (store.times.size == 1) toast("Keep at least one time")
                        else { store.times = store.times - t; Alarms.arm(this@MainActivity); show(1) }
                    }, lp(top = dp(8)))
                }
                addView(button("Add time", false) {
                    if (store.times.size >= 8) toast("Max 8 times")
                    else TimePickerDialog(this@MainActivity, { _, h, m ->
                        store.times = (store.times + "%02d:%02d".format(h, m)).distinct()
                        Alarms.arm(this@MainActivity)
                        show(1)
                    }, 3, 0, true).show()
                }, lp(top = dp(8)))
            } else {
                val choices = listOf(1, 2, 3, 4, 6, 8, 12, 24, 48, 72, 168)
                addView(button("Every ${store.hours} h (tap to change)", false) {
                    AlertDialog.Builder(this@MainActivity).setItems(choices.map { "$it hours" }.toTypedArray()) { _, i ->
                        store.hours = choices[i]
                        Alarms.arm(this@MainActivity)
                        show(1)
                    }.show()
                }, lp(top = dp(8)))
            }
            addView(toggle("Only when screen is off", "Waits for idle (forced after 3 h)", store.flag("only_idle")) { store.setFlag("only_idle", it) }, lp(top = dp(8)))
            addView(toggle("Notify after scheduled clean", "Shows how much was freed", store.flag("notify")) { store.setFlag("notify", it) })
        }
        return page(
            schedule,
            flags(
                "App caches", Triple("app_cache", "App cache", "Root and Shizuku"),
                Triple("code_cache", "Code cache", "Root only"), Triple("external_cache", "External cache", "Root only"),
                Triple("include_system", "Include system apps", "Root only"), Triple("skip_fg", "Skip the app on screen", "Root only")
            ),
            flags(
                "Junk to clean", Triple("thumbs", "Thumbnail caches", "Gallery rebuilds them"),
                Triple("tmp", "Temp and partial downloads", "Older than 2 days"),
                Triple("trash", "Old trash", "Older than 7 days"), Triple("empty_dirs", "Empty folders", "")
            )
        )
    }

    private fun appsTab(): View {
        var filter = 0
        var query = ""
        var rows: List<AppInfo> = emptyList()
        val labels = HashMap<String, String>()
        fun label(p: String) = labels.getOrPut(p) {
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
        }
        val adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int) = rows[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val a = rows[position]
                return row().apply {
                    setPadding(0, dp(4), 0, dp(4))
                    addView(ImageView(context).apply {
                        setImageDrawable(runCatching { packageManager.getApplicationIcon(a.pkg) }.getOrNull() ?: getDrawable(R.drawable.ic_leaf))
                    }, lp(dp(40), dp(40)).apply { marginEnd = dp(12) })
                    val info = "Cache ${human(a.kb)}${if (a.system) " · system" else ""}"
                    if (mode == Mode.ROOT) {
                        addView(toggle(label(a.pkg), "$info · switch on to protect", a.pkg in store.protected) {
                            store.protected = if (it) store.protected + a.pkg else store.protected - a.pkg
                        }, lp(0, weight = 1f))
                    } else {
                        addView(column().apply {
                            addView(text(label(a.pkg), 15f))
                            addView(text("$info · tap to open", 12f, Palette.mute))
                        }, lp(0, weight = 1f))
                        setOnClickListener { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri(a.pkg))) }
                    }
                    minimumHeight = dp(56)
                }
            }
        }
        val empty = text("Tap Refresh to read the app list", 14f, Palette.mute).apply { gravity = Gravity.CENTER }
        fun refill() {
            rows = apps.filter {
                (query.isEmpty() || it.pkg.contains(query, true) || label(it.pkg).contains(query, true)) &&
                    when (filter) { 1 -> !it.system; 2 -> it.system; 3 -> it.pkg in store.protected; else -> true }
            }
            empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
            if (rows.isEmpty() && apps.isNotEmpty()) empty.text = "No apps match"
            adapter.notifyDataSetChanged()
        }
        fun load() {
            var result: List<AppInfo> = emptyList()
            val started = Jobs.start(store, "App list", {
                if (!usageAllowed()) error("Allow Usage access for this app, then tap Refresh")
                result = readApps()
                "${result.size} apps"
            }) { ok -> if (ok) { apps = result; if (tab == 2) refill() } }
            if (!started) busyToast()
        }
        val names = listOf("All", "User", "System", "Protected")
        val filterButton = button("Show: All", false) {}
        filterButton.setOnClickListener { filter = (filter + 1) % 4; filterButton.text = "Show: ${names[filter]}"; refill() }
        val search = EditText(this).apply {
            hint = "Search apps"
            setSingleLine()
            setTextColor(Palette.ink)
            setHintTextColor(Palette.mute)
            background = shape(Palette.glass, 99, Palette.rim)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s.toString().trim(); refill() }
            })
        }
        val view = column().apply {
            addView(search)
            addView(row().apply {
                addView(filterButton, lp(0, weight = 1f))
                addView(button("Refresh", false) { load() }, lp(0, weight = 1f).apply { marginStart = dp(8) })
            }, lp(top = dp(8)))
            addView(text(if (mode == Mode.ROOT) "Protected apps keep their cache." else "Tap an app, then Storage, then Clear cache.", 12f, Palette.mute), lp(top = dp(8)))
            if (!usageAllowed()) addView(button("Allow usage access", false) { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }, lp(top = dp(8)))
            addView(empty, lp(top = dp(24)))
            addView(ListView(context).apply { this.adapter = adapter; divider = null }, lp(h = 0, weight = 1f))
        }
        refill()
        if (apps.isEmpty() && !Jobs.busy && usageAllowed()) view.post { load() }
        return view
    }

    private data class Category(val id: String, val name: String, val note: String, val preselect: Boolean)
    private val categories = listOf(
        Category("thumb", "Thumbnail caches", "Safe. Gallery rebuilds them.", true),
        Category("tmp", "Temp and partial downloads", "Unfinished downloads will not resume.", true),
        Category("trash", "Old trash", "Trashed files older than 7 days.", true),
        Category("emptydir", "Empty folders", "Outside Android/.", true),
        Category("emptyfile", "Empty files", "Review first, some apps use them.", false),
        Category("corrupt", "Corrupt files", "Review first.", false),
        Category("big", "Large files", "Over 100 MB. These may be your own files.", false)
    )

    private fun shortPath(p: String) = p.removePrefix("/data/media/0").removePrefix(Environment.getExternalStorageDirectory().absolutePath)

    private fun scanner(): View {
        val results = column()
        val scan = button("Scan storage") {
            if (needsFiles()) { askFiles(); return@button }
            val started = Jobs.start(store, "Storage scan", {
                val items = Engine(applicationContext, Access.detect()).scan()
                store.saveScan(items)
                "${items.size} items found"
            }) { ok ->
                if (ok) {
                    val safe = categories.filter { it.preselect }.map { it.id }
                    selected = store.loadScan().filter { it.category in safe }.map { it.path }.toMutableSet()
                    if (tab == 3) show(3)
                }
            }
            if (!started) busyToast()
        }
        val items = store.loadScan()
        selected.retainAll(items.map { it.path }.toSet())
        val delete = button("Delete selected") {
            val chosen = items.filter { it.path in selected }
            if (chosen.isEmpty()) toast("Nothing selected")
            else AlertDialog.Builder(this).setTitle("Delete ${chosen.size} items?").setMessage("This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ ->
                    val started = Jobs.start(store, "Delete", {
                        val (n, bytes) = Engine(applicationContext, Access.detect()).delete(chosen)
                        val kb = bytes / 1024
                        store.setLong("total_kb", store.long("total_kb") + kb)
                        store.saveScan(items - chosen.toSet())
                        "$n items, ${human(kb)} freed"
                    }) { if (tab == 3) show(3) }
                    if (!started) busyToast()
                }.show()
        }
        categories.forEach { c ->
            val list = items.filter { it.category == c.id }
            if (list.isEmpty()) return@forEach
            results.addView(card(c.name).apply {
                addView(text("${list.size} items, ${human(list.sumOf { it.bytes } / 1024)} · ${c.note}", 12f, Palette.mute))
                val body = column()
                fun fill(all: Boolean) {
                    body.removeAllViews()
                    (if (all) list else list.take(5)).forEach { item ->
                        body.addView(CheckBox(context).apply {
                            text = "${shortPath(item.path)}  ${if (item.bytes > 0) human(item.bytes / 1024) else ""}"
                            textSize = 12.5f
                            setTextColor(Palette.ink)
                            minHeight = dp(44)
                            isChecked = item.path in selected
                            setOnCheckedChangeListener { _, v -> if (v) selected.add(item.path) else selected.remove(item.path) }
                        })
                    }
                }
                addView(row().apply {
                    addView(button("Select all", false) {
                        val paths = list.map { it.path }
                        if (selected.containsAll(paths)) selected.removeAll(paths.toSet()) else selected.addAll(paths)
                        fill(false)
                    }, lp(0, weight = 1f))
                    if (list.size > 5) addView(button("Show all", false) { fill(true) }, lp(0, weight = 1f).apply { marginStart = dp(8) })
                }, lp(top = dp(8)))
                addView(body)
                fill(false)
            }, lp(top = dp(12)))
        }
        val intro = card("File scanner").apply {
            addView(text("Finds thumbnails, temp files, trash, empty, corrupt and large files. Nothing is deleted until you confirm.", 13f, Palette.mute))
            addView(scan, lp(top = dp(12)))
            if (items.isNotEmpty()) addView(delete, lp(top = dp(8)))
        }
        onJob = { s -> scan.alpha = if (s.phase == Phase.RUNNING) 0.7f else 1f }
        return page(intro, results)
    }

    private fun logTab(): View {
        val log = text(store.readLog().ifEmpty { "Empty" }, 12f, Palette.mute).apply { typeface = android.graphics.Typeface.MONOSPACE }
        val card = card("Log").apply {
            addView(log, lp(top = dp(8)))
            addView(button("Clear", false) { store.clearLog(); show(4) }, lp(top = dp(12)))
        }
        var last = Jobs.state
        onJob = { s -> if (s !== last) { last = s; log.text = store.readLog().ifEmpty { "Empty" } } }
        return page(card).apply { setBackgroundColor(Color.TRANSPARENT) }
    }
}
