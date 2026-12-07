package com.mnm.filearranger

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * File Arranger – main screen.
 *   Arrange:  <folder>/Sorted/<Category>/<Year>/<Month>, duplicates to Sorted/Duplicates
 *   Sort work photos, Clean & Compress, Daily auto-sort.
 */
class MainActivity : Activity() {

    private val root: File = Environment.getExternalStorageDirectory()
    private val quickFolders = listOf(
        "Download" to "Download",
        "Camera (DCIM/Camera)" to "DCIM/Camera",
        "Pictures" to "Pictures",
        "Screenshots" to "Pictures/Screenshots",
        "Documents" to "Documents",
        "WhatsApp Images" to "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
        "WhatsApp Documents" to "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents",
        "Other (type path below)" to ""
    )

    private lateinit var arranger: Arranger
    private lateinit var pathInput: EditText
    private lateinit var subfolderCheck: CheckBox
    private lateinit var categoryCheck: CheckBox
    private lateinit var logView: TextView
    private lateinit var pageScroll: ScrollView
    private lateinit var buttons: List<View>
    private lateinit var autoTime: TextView
    private lateinit var autoLast: TextView
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arranger = Arranger(this)
        buildUi()
        askPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        if (::autoLast.isInitialized) autoLast.text = AutoSort.lastRunText(this)
    }

    private fun folder() = File(pathInput.text.toString().trim())

    // =====================================================================
    //  UI
    // =====================================================================
    private fun buildUi() {
        val c = this
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(Ui.header(this, "File Arranger", "Sort  •  Arrange  •  Clean"))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, Ui.dp(c, 24))
        }

        // ----- Folder -----
        val folderCard = Ui.card(this)
        folderCard.addView(Ui.sectionTitle(this, "Folder", R.drawable.ic_folder))
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(c, android.R.layout.simple_spinner_dropdown_item, quickFolders.map { it.first })
            background = Ui.rounded(c, Ui.GREEN_LIGHT, 10)
            setPadding(Ui.dp(c, 8), 0, 0, 0)
        }
        folderCard.addView(spinner, LinearLayout.LayoutParams(MATCH_PARENT, Ui.dp(this, 46)))
        pathInput = EditText(this).apply {
            setText(File(root, "Download").absolutePath)
            textSize = 13f; setTextColor(Ui.MUTED); isSingleLine = true
            background = Ui.rounded(c, Color.WHITE, 10, Ui.LINE)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10))
        }
        folderCard.addView(pathInput, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.dp(c, 8) })
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val rel = quickFolders[pos].second
                if (rel.isNotEmpty()) pathInput.setText(File(root, rel).absolutePath)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        body.addView(folderCard, Ui.cardParams(this))

        // ----- Arrange -----
        val arrangeCard = Ui.card(this)
        arrangeCard.addView(Ui.sectionTitle(this, "Arrange files", R.drawable.ic_arrange))
        arrangeCard.addView(Ui.hint(this, "Sorted  ›  Category  ›  Year  ›  Month\n" +
                "e.g. Sorted › Photos › People › 2026 › 12-December\nExtra copies of the same file go to Sorted › Duplicates"))
        categoryCheck = Ui.styleCheck(this, CheckBox(this).apply { text = "Find photo category (People, Scenery…)"; isChecked = true })
        arrangeCard.addView(categoryCheck)
        subfolderCheck = Ui.styleCheck(this, CheckBox(this).apply { text = "Include files inside subfolders"; isChecked = false })
        arrangeCard.addView(subfolderCheck)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Ui.dp(c, 10), 0, 0) }
        val previewBtn = Ui.button(this, "Preview", R.drawable.ic_preview, Ui.Style.OUTLINED)
        val arrangeBtn = Ui.button(this, "Arrange", R.drawable.ic_check, Ui.Style.FILLED)
        val undoBtn = Ui.button(this, "Undo", R.drawable.ic_undo, Ui.Style.SOFT, Ui.MUTED)
        listOf(previewBtn, arrangeBtn, undoBtn).forEachIndexed { i, b ->
            row.addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, if (i == 1) 1.3f else 1f).apply {
                if (i > 0) marginStart = Ui.dp(c, 8)
            })
        }
        arrangeCard.addView(row)
        body.addView(arrangeCard, Ui.cardParams(this))

        // ----- Tiles -----
        val workTile = Ui.tile(this, "Sort work photos", "Check Dam, Drain, Plantation… with photo stamp",
            R.drawable.ic_camera, Color.parseColor("#E08E00"))
        workTile.setOnClickListener { openWith(SortPhotosActivity::class.java, SortPhotosActivity.EXTRA_FOLDER) }
        body.addView(workTile, Ui.cardParams(this))

        val cleanTile = Ui.tile(this, "Clean & Compress", "Big files, duplicates, old APKs • ZIP • smaller photos",
            R.drawable.ic_compress, Ui.TEAL)
        cleanTile.setOnClickListener { openWith(CleanActivity::class.java, CleanActivity.EXTRA_FOLDER) }
        body.addView(cleanTile, Ui.cardParams(this))

        // ----- Daily auto-sort -----
        body.addView(buildAutoCard(), Ui.cardParams(this))

        // ----- Results -----
        val logCard = Ui.card(this)
        logCard.addView(Ui.sectionTitle(this, "Results", R.drawable.ic_log))
        logView = TextView(this).apply {
            textSize = 12f; typeface = Typeface.MONOSPACE; setTextColor(Ui.TEXT)
            text = "Tip: tap Preview first to see what will happen.\nNothing is moved until you tap Arrange."
        }
        logCard.addView(logView)
        body.addView(logCard, Ui.cardParams(this))

        pageScroll = ScrollView(this).apply { addView(body); isFillViewport = true }
        page.addView(pageScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        buttons = listOf(previewBtn, arrangeBtn, undoBtn, workTile, cleanTile)

        previewBtn.setOnClickListener { run(dryRun = true) }
        arrangeBtn.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Arrange files?")
                .setMessage("Files go into Sorted › Category › Year › Month. You can Undo later.")
                .setPositiveButton("Arrange") { _, _ -> run(dryRun = false) }
                .setNegativeButton("Cancel", null)
                .show()
        }
        undoBtn.setOnClickListener { undo() }
        setContentView(page)
    }

    private fun buildAutoCard(): LinearLayout {
        val c = this
        val card = Ui.card(this)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(Ui.sectionTitle(this, "Sort every day automatically", R.drawable.ic_bolt).apply { setPadding(0, 0, 0, 0) },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            isChecked = AutoSort.isOn(c)
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Ui.GREEN2, Color.parseColor("#BDBDBD")))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.parseColor("#81C784"), Color.parseColor("#E0E0E0")))
        }
        top.addView(sw)
        card.addView(top)

        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, Ui.dp(c, 8), 0, 0) }
        details.addView(Ui.hint(this, "New files are moved into Sorted by themselves, once a day."))

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 4))
        }
        timeRow.addView(TextView(this).apply { text = "Time"; textSize = 14f; setTextColor(Ui.TEXT) },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        autoTime = Ui.button(this, AutoSort.timeText(this), null, Ui.Style.SOFT).apply {
            minHeight = Ui.dp(c, 40)
            setOnClickListener {
                TimePickerDialog(c, { _, h, m ->
                    AutoSort.setTime(c, h, m)
                    text = AutoSort.timeText(c)
                    if (AutoSort.isOn(c)) AutoSort.schedule(c)
                }, AutoSort.hour(c), AutoSort.minute(c), false).show()
            }
        }
        timeRow.addView(autoTime)
        details.addView(timeRow)

        details.addView(TextView(this).apply { text = "Folders"; textSize = 14f; setTextColor(Ui.TEXT); setPadding(0, Ui.dp(c, 6), 0, 0) })
        val chosen = AutoSort.folders(this)
        AutoSort.FOLDER_CHOICES.forEach { (label, rel) ->
            details.addView(Ui.styleCheck(this, CheckBox(this).apply {
                text = label
                isChecked = rel in chosen
                setOnCheckedChangeListener { _, on -> AutoSort.setFolder(c, rel, on) }
            }))
        }

        autoLast = Ui.hint(this, AutoSort.lastRunText(this)).apply { setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 6)) }
        details.addView(autoLast)

        val bgRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val battery = Ui.button(this, "Allow in background", null, Ui.Style.OUTLINED).apply {
            textSize = 13f; minHeight = Ui.dp(c, 42)
            setOnClickListener {
                toast("Find File Arranger → set battery to \"Unrestricted\"")
                try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
        }
        val now = Ui.button(this, "Run now", null, Ui.Style.SOFT).apply {
            textSize = 13f; minHeight = Ui.dp(c, 42)
            setOnClickListener {
                if (!hasPermission()) { askPermissionIfNeeded(); return@setOnClickListener }
                AutoSort.runNow(c); toast("Sorting in background… you will get a notification")
            }
        }
        bgRow.addView(battery, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.4f))
        bgRow.addView(now, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(c, 8) })
        details.addView(bgRow)

        details.visibility = if (sw.isChecked) View.VISIBLE else View.GONE
        card.addView(details)

        sw.setOnCheckedChangeListener { _, on ->
            if (on && !hasPermission()) { askPermissionIfNeeded(); sw.isChecked = false; return@setOnCheckedChangeListener }
            AutoSort.setOn(c, on)
            details.visibility = if (on) View.VISIBLE else View.GONE
            if (on) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
                AutoSort.schedule(c)
                toast("Daily sorting ON at ${AutoSort.timeText(c)}")
            } else {
                AutoSort.cancel(c)
                toast("Daily sorting OFF")
            }
        }
        return card
    }

    private fun openWith(cls: Class<*>, extra: String) {
        if (!hasPermission()) { askPermissionIfNeeded(); return }
        val f = folder()
        if (!f.isDirectory) { toast("Folder not found: ${f.path}"); return }
        startActivity(Intent(this, cls).putExtra(extra, f.absolutePath))
    }

    // =====================================================================
    //  Permissions
    // =====================================================================
    private fun hasPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun askPermissionIfNeeded() {
        if (hasPermission()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AlertDialog.Builder(this)
                .setTitle("Permission needed")
                .setMessage("To move your files, allow \"All files access\" for File Arranger on the next screen.")
                .setPositiveButton("Open settings") { _, _ ->
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }
                .setNegativeButton("Later", null)
                .show()
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }

    // =====================================================================
    //  Arrange / Undo
    // =====================================================================
    private fun run(dryRun: Boolean) {
        if (!hasPermission()) { askPermissionIfNeeded(); return }
        val f = folder()
        if (!f.isDirectory) { toast("Folder not found: ${f.path}"); return }
        val includeSub = subfolderCheck.isChecked
        val useCat = categoryCheck.isChecked
        setBusy(true)
        log(if (dryRun) "PREVIEW (nothing is moved)\n" else "ARRANGING into ${f.name}/Sorted …\n", clear = true)
        Thread {
            val r = arranger.arrange(f, includeSub, useCat, dryRun) { log(it) }
            log(buildString {
                append("\n——— Summary ———\n")
                if (r.counts.isEmpty()) append("Nothing to arrange – no new loose files in this folder.\n")
                else r.counts.forEach { (t, n) -> append("$t: $n\n") }
                if (r.skipped > 0) append("Skipped (still downloading / empty): ${r.skipped}\n")
                if (r.counts.isNotEmpty()) {
                    if (dryRun) append("\nTap Arrange to move these files.")
                    else append("\nMoved ${r.moved} files" + (if (r.duplicates > 0) " (${r.duplicates} duplicates)" else "") +
                            (if (r.failed > 0) ", ${r.failed} failed." else "."))
                }
            })
            ui.post { setBusy(false) }
        }.start()
    }

    private fun undo() {
        if (!hasPermission()) { askPermissionIfNeeded(); return }
        val f = folder()
        setBusy(true)
        log("UNDOING last arrange…\n", clear = true)
        Thread {
            val n = arranger.undo(f)
            log(if (n < 0) "Nothing to undo in this folder." else "Moved $n files back to where they were.")
            ui.post { setBusy(false) }
        }.start()
    }

    // ---------- Helpers ----------
    private fun log(msg: String, clear: Boolean = false) = ui.post {
        if (clear) logView.text = ""
        logView.append(msg + "\n")
        pageScroll.post { pageScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setBusy(busy: Boolean) = buttons.forEach { it.isEnabled = !busy; it.alpha = if (busy) 0.5f else 1f }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
