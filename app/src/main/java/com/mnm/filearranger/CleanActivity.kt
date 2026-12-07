package com.mnm.filearranger

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.media.ExifInterface
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Clean-up helper (big files, old APK installers, duplicates, empty folders) and Compress (ZIP / smaller photos).
 * Nothing is deleted without your tick and a confirmation.
 */
class CleanActivity : Activity() {

    companion object { const val EXTRA_FOLDER = "folder" }

    private lateinit var folder: File
    private lateinit var listArea: LinearLayout
    private lateinit var deleteBtn: android.widget.Button
    private lateinit var scanBtn: android.widget.Button
    private lateinit var wholePhone: CheckBox
    private lateinit var logView: TextView
    private lateinit var scroll: ScrollView
    private val ui = Handler(Looper.getMainLooper())
    private val selected = LinkedHashSet<File>()
    private var emptyDirs = listOf<File>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folder = File(intent.getStringExtra(EXTRA_FOLDER) ?: Environment.getExternalStorageDirectory().absolutePath)
        buildUi()
    }

    // =====================================================================
    //  UI
    // =====================================================================
    private fun buildUi() {
        val c = this
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(Ui.header(this, "Clean & Compress", folder.name) { finish() })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, Ui.dp(c, 24)) }

        // ----- Clean -----
        val clean = Ui.card(this)
        clean.addView(Ui.sectionTitle(this, "Free up space", R.drawable.ic_preview))
        clean.addView(Ui.hint(this, "Finds big files, old APK installers, duplicate copies and empty folders. " +
                "You choose what to delete."))
        wholePhone = Ui.styleCheck(this, CheckBox(this).apply { text = "Scan whole phone storage (slower)" })
        clean.addView(wholePhone)
        scanBtn = Ui.button(this, "Scan", R.drawable.ic_preview, Ui.Style.FILLED).apply { setOnClickListener { scan() } }
        clean.addView(scanBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.dp(c, 6) })
        listArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, Ui.dp(c, 6), 0, 0) }
        clean.addView(listArea)
        deleteBtn = Ui.button(this, "Delete selected", R.drawable.ic_check, Ui.Style.FILLED, Color.parseColor("#C62828")).apply {
            visibility = View.GONE
            setOnClickListener { confirmDelete() }
        }
        clean.addView(deleteBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.dp(c, 8) })
        body.addView(clean, Ui.cardParams(this))

        // ----- Compress -----
        val comp = Ui.card(this)
        comp.addView(Ui.sectionTitle(this, "Compress \"${folder.name}\"", R.drawable.ic_compress))
        comp.addView(Ui.hint(this, "Your original files are never changed."))
        val zip = Ui.button(this, "Make one ZIP file (to send / upload)", null, Ui.Style.SOFT).apply { setOnClickListener { zipFolder() } }
        val med = Ui.button(this, "Smaller photos – Medium (~300 KB, for reports)", null, Ui.Style.SOFT).apply {
            setOnClickListener { shrinkPhotos(1600, 75) } }
        val small = Ui.button(this, "Smaller photos – Small (~100 KB, for WhatsApp)", null, Ui.Style.SOFT).apply {
            setOnClickListener { shrinkPhotos(1024, 60) } }
        listOf(zip, med, small).forEach {
            it.textSize = 13.5f
            comp.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.dp(c, 8) })
        }
        body.addView(comp, Ui.cardParams(this))

        // ----- Results -----
        val logCard = Ui.card(this)
        logCard.addView(Ui.sectionTitle(this, "Results", R.drawable.ic_log))
        logView = TextView(this).apply { textSize = 12f; typeface = Typeface.MONOSPACE; setTextColor(Ui.TEXT); text = "—" }
        logCard.addView(logView)
        body.addView(logCard, Ui.cardParams(this))

        scroll = ScrollView(this).apply { addView(body); isFillViewport = true }
        page.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    // =====================================================================
    //  Clean-up
    // =====================================================================
    private fun scan() {
        val base = if (wholePhone.isChecked) Environment.getExternalStorageDirectory() else folder
        scanBtn.isEnabled = false; scanBtn.text = "Scanning…"
        listArea.removeAllViews(); selected.clear(); deleteBtn.visibility = View.GONE
        Thread {
            val all = base.walkTopDown()
                .onEnter { d -> d.name != "Android" || d == base }       // skip app-internal data
                .filter { it.isFile && !it.name.startsWith(".") }
                .toList()
            val dupDir = File(folder, "${Arranger.SORTED}/${Arranger.DUPLICATES}")
            val dups = (dupDir.listFiles() ?: emptyArray()).filter { it.isFile && !it.name.startsWith(".") }
            val apks = all.filter { it.extension.lowercase(Locale.ROOT) in setOf("apk", "apks", "xapk") }
            val skip = (apks + dups).toHashSet()
            val big = all.filter { it.length() >= 50L * 1024 * 1024 && it !in skip }
                .sortedByDescending { it.length() }
            val empties = base.walkBottomUp()
                .filter { it.isDirectory && it != base && it.listFiles()?.isEmpty() == true }.toList()
            ui.post {
                emptyDirs = empties
                scanBtn.isEnabled = true; scanBtn.text = "Scan again"
                addGroup("Duplicate copies", "Exact copies found while sorting – safe to delete", dups, true)
                addGroup("Old APK installers", "App installer files – not needed after installing", apks, true)
                addGroup("Big files (over 50 MB)", "Check before deleting – may be important videos", big, false)
                if (empties.isNotEmpty()) listArea.addView(Ui.hint(this, "\n${empties.size} empty folders will also be removed."))
                if (dups.isEmpty() && apks.isEmpty() && big.isEmpty() && empties.isEmpty())
                    listArea.addView(Ui.hint(this, "\nAll clean! Nothing to delete. 👍"))
                updateDeleteBtn()
            }
        }.start()
    }

    private fun addGroup(title: String, note: String, files: List<File>, preselect: Boolean) {
        if (files.isEmpty()) return
        val c = this
        val total = files.sumOf { it.length() }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(c, Ui.GREEN_LIGHT, 10)
            setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 8))
        }
        val all = Ui.styleCheck(this, CheckBox(this).apply {
            text = "$title  •  ${files.size} files  •  ${Arranger.size(total)}"
            setTypeface(typeface, Typeface.BOLD)
            isChecked = preselect
        })
        head.addView(all)
        head.addView(Ui.hint(this, note).apply { textSize = 12f })
        listArea.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.dp(c, 10) })

        val boxes = mutableListOf<CheckBox>()
        files.take(200).forEach { f ->
            val cb = Ui.styleCheck(this, CheckBox(this).apply {
                text = "${f.name}\n${Arranger.size(f.length())}  •  ${f.parentFile?.name ?: ""}"
                textSize = 12.5f
                isChecked = preselect
                setOnCheckedChangeListener { _, on -> if (on) selected.add(f) else selected.remove(f); updateDeleteBtn() }
            })
            if (preselect) selected.add(f)
            boxes.add(cb)
            listArea.addView(cb)
        }
        if (files.size > 200) listArea.addView(Ui.hint(this, "… and ${files.size - 200} more (scan again after deleting)"))
        all.setOnCheckedChangeListener { _, on -> boxes.forEach { it.isChecked = on } }
    }

    private fun updateDeleteBtn() {
        val n = selected.size
        deleteBtn.visibility = if (n > 0 || emptyDirs.isNotEmpty()) View.VISIBLE else View.GONE
        deleteBtn.text = if (n > 0) "Delete $n files  (${Arranger.size(selected.sumOf { it.length() })})" else "Remove empty folders"
    }

    private fun confirmDelete() {
        val n = selected.size
        val msg = (if (n > 0) "$n files (${Arranger.size(selected.sumOf { it.length() })}) will be deleted permanently.\n" else "") +
                (if (emptyDirs.isNotEmpty()) "${emptyDirs.size} empty folders will be removed.\n" else "") +
                "\nThis cannot be undone."
        AlertDialog.Builder(this)
            .setTitle("Delete?")
            .setMessage(msg)
            .setPositiveButton("Delete") { _, _ -> doDelete() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun doDelete() {
        val files = selected.toList()
        deleteBtn.isEnabled = false
        Thread {
            var freed = 0L; var ok = 0
            files.forEach { f -> val s = f.length(); if (f.delete()) { freed += s; ok++ } }
            var dirs = 0
            emptyDirs.forEach { if (it.listFiles()?.isEmpty() == true && it.delete()) dirs++ }
            log("🗑 Deleted $ok files, freed ${Arranger.size(freed)}" + (if (dirs > 0) ", removed $dirs empty folders" else ""), true)
            ui.post {
                deleteBtn.isEnabled = true
                Toast.makeText(this, "Freed ${Arranger.size(freed)}", Toast.LENGTH_LONG).show()
                scan()
            }
        }.start()
    }

    // =====================================================================
    //  Compress
    // =====================================================================
    private fun stamp() = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(java.util.Date())

    private fun allFiles(dir: File): List<File> =
        (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }.flatMap {
            if (it.isDirectory) allFiles(it) else listOf(it)
        }

    private fun zipFolder() {
        log("Making ZIP of ${folder.name}…\n", true)
        Thread {
            val out = File(folder.parentFile, "${folder.name}_${stamp()}.zip")
            try {
                val files = allFiles(folder)
                java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { zip ->
                    files.forEachIndexed { i, f ->
                        val entry = java.util.zip.ZipEntry(folder.name + "/" + f.relativeTo(folder).path)
                        entry.time = f.lastModified()
                        zip.putNextEntry(entry)
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        if (i % 20 == 0) log("  ${i + 1} / ${files.size}")
                    }
                }
                log("\n✓ Done: ${files.size} files\n${Arranger.size(files.sumOf { it.length() })} → ${Arranger.size(out.length())}\nSaved as:\n${out.absolutePath}")
            } catch (e: Exception) {
                out.delete(); log("✗ Failed: ${e.message}")
            }
        }.start()
    }

    private fun shrinkPhotos(maxSide: Int, quality: Int) {
        log("Making smaller copies of photos…\n(originals are not changed)\n", true)
        Thread {
            val outRoot = File(folder.parentFile, "${folder.name}_compressed")
            val photoTypes = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")
            val keepTags = arrayOf(
                ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
                ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL)
            val files = allFiles(folder)
            var before = 0L; var after = 0L; var done = 0; var failed = 0
            files.forEachIndexed { i, f ->
                val rel = f.relativeTo(folder).path
                val isPhoto = f.extension.lowercase(Locale.ROOT) in photoTypes
                val dest = if (isPhoto) File(outRoot, rel.substringBeforeLast('.') + ".jpg") else File(outRoot, rel)
                dest.parentFile?.mkdirs()
                before += f.length()
                try {
                    if (!isPhoto) f.copyTo(dest, overwrite = true)
                    else {
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(f.absolutePath, bounds)
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
                        var bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath,
                            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw Exception("cannot read")
                        val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
                        if (scale < 1f) bmp = android.graphics.Bitmap.createScaledBitmap(
                            bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
                        val oldExif = try { ExifInterface(f.absolutePath) } catch (_: Exception) { null }
                        val deg = when (oldExif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                            else -> 0f
                        }
                        if (deg != 0f) bmp = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height,
                            android.graphics.Matrix().apply { postRotate(deg) }, true)
                        dest.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, it) }
                        bmp.recycle()
                        if (oldExif != null) try {
                            val newExif = ExifInterface(dest.absolutePath)
                            keepTags.forEach { t -> oldExif.getAttribute(t)?.let { newExif.setAttribute(t, it) } }
                            newExif.saveAttributes()
                        } catch (_: Exception) { }
                    }
                    dest.setLastModified(f.lastModified())
                    after += dest.length(); done++
                } catch (e: Exception) { failed++; log("✗ ${f.name}: ${e.message}") }
                if (i % 10 == 0) log("  ${i + 1} / ${files.size}")
            }
            log("\n✓ Done: $done files" + (if (failed > 0) ", $failed failed" else "") +
                    "\n${Arranger.size(before)} → ${Arranger.size(after)}\nSaved in:\n${outRoot.absolutePath}")
        }.start()
    }

    private fun log(msg: String, clear: Boolean = false) = ui.post {
        if (clear) logView.text = ""
        logView.append(msg + "\n")
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
