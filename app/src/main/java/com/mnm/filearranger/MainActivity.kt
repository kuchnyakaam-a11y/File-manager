package com.mnm.filearranger

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import android.widget.AdapterView
import android.view.View
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * File Arranger
 * Finds the type of every file in a folder (Photos, Videos, Audio, Documents...)
 * and moves it into:  <folder>/<Type>/<Year>/<MM-Month>/file
 * Example: Download/Photos/2026/12-December/IMG_1234.jpg
 */
class MainActivity : Activity() {

    // ---------- File type rules ----------
    private val typeMap: Map<String, String> = buildMap {
        listOf("jpg", "jpeg", "png", "heic", "heif", "webp", "gif", "bmp", "dng", "raw")
            .forEach { put(it, "Photos") }
        listOf("mp4", "mkv", "3gp", "mov", "avi", "webm", "m4v", "wmv", "flv")
            .forEach { put(it, "Videos") }
        listOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "amr", "flac", "wma")
            .forEach { put(it, "Audio") }
        listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv",
            "odt", "ods", "odp", "rtf", "kml", "kmz")
            .forEach { put(it, "Documents") }
        listOf("zip", "rar", "7z", "tar", "gz").forEach { put(it, "Archives") }
        put("apk", "Apps"); put("apks", "Apps"); put("xapk", "Apps")
    }
    private val photoExt = setOf("jpg", "jpeg", "png", "heic", "heif", "webp", "dng")
    private val typeFolders = setOf("Photos", "Videos", "Audio", "Documents", "Archives", "Apps", "Others")
    private val undoFileName = ".file_arranger_undo.txt"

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

    private lateinit var pathInput: EditText
    private lateinit var subfolderCheck: CheckBox
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var buttons: List<Button>
    private val ui = Handler(Looper.getMainLooper())

    private data class Move(val from: File, val to: File)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        askPermissionIfNeeded()
    }

    // ---------- UI (built in code, no XML needed) ----------
    private fun buildUi() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        layout.addView(TextView(this).apply {
            text = "Choose a folder to arrange"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
        })

        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            quickFolders.map { it.first })
        layout.addView(spinner, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        pathInput = EditText(this).apply {
            setText(File(root, "Download").absolutePath)
            textSize = 14f
            isSingleLine = true
        }
        layout.addView(pathInput, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val rel = quickFolders[pos].second
                if (rel.isNotEmpty()) pathInput.setText(File(root, rel).absolutePath)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        subfolderCheck = CheckBox(this).apply {
            text = "Also include files inside subfolders"
            isChecked = false
        }
        layout.addView(subfolderCheck)

        layout.addView(TextView(this).apply {
            text = "Files go to: Folder / Type / Year / Month\n(e.g. Photos/2026/12-December)"
            textSize = 13f
            setPadding(0, pad / 2, 0, pad / 2)
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val previewBtn = Button(this).apply { text = "Preview" }
        val arrangeBtn = Button(this).apply { text = "Arrange" }
        val undoBtn = Button(this).apply { text = "Undo" }
        listOf(previewBtn, arrangeBtn, undoBtn).forEach {
            row.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        layout.addView(row)

        val workBtn = Button(this).apply {
            text = "📷 Sort work photos (Check Dam, Drain, Plantation…)"
            isAllCaps = false
        }
        workBtn.setOnClickListener {
            if (!hasPermission()) { askPermissionIfNeeded(); return@setOnClickListener }
            val folder = File(pathInput.text.toString().trim())
            if (!folder.isDirectory) { toast("Folder not found: ${folder.path}"); return@setOnClickListener }
            startActivity(Intent(this, SortPhotosActivity::class.java)
                .putExtra(SortPhotosActivity.EXTRA_FOLDER, folder.absolutePath))
        }
        layout.addView(workBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val compressBtn = Button(this).apply { text = "🗜 Compress whole folder"; isAllCaps = false }
        compressBtn.setOnClickListener { compressMenu() }
        layout.addView(compressBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        buttons = listOf(previewBtn, arrangeBtn, undoBtn, workBtn, compressBtn)

        previewBtn.setOnClickListener { run(dryRun = true) }
        arrangeBtn.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Arrange files?")
                .setMessage("Files in this folder will be moved into Type/Year/Month folders. You can Undo later.")
                .setPositiveButton("Arrange") { _, _ -> run(dryRun = false) }
                .setNegativeButton("Cancel", null)
                .show()
        }
        undoBtn.setOnClickListener { undo() }

        logView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP
            text = "Tip: tap Preview first to see what will happen."
        }
        logScroll = ScrollView(this).apply { addView(logView) }
        layout.addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        setContentView(layout)
    }

    // ---------- Permissions ----------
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
                        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }
                .setNegativeButton("Later", null)
                .show()
        } else {
            requestPermissions(arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }

    // ---------- Core logic ----------
    private fun typeOf(file: File): String =
        typeMap[file.extension.lowercase(Locale.ROOT)] ?: "Others"

    /** Best date for the file: photo's EXIF "taken" date if present, else last-modified date. */
    private fun dateOf(file: File): Long {
        if (file.extension.lowercase(Locale.ROOT) in photoExt) {
            try {
                val exif = ExifInterface(file.absolutePath)
                val s = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                if (s != null) {
                    SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.let { return it.time }
                }
            } catch (_: Exception) { }
        }
        return file.lastModified()
    }

    private fun collectFiles(dir: File, includeSub: Boolean, top: File): List<File> {
        val out = mutableListOf<File>()
        dir.listFiles()?.forEach { f ->
            if (f.name.startsWith(".")) return@forEach              // skip hidden files
            if (f.isFile) out.add(f)
            else if (includeSub && f.isDirectory) {
                // never re-sort folders this app already created
                if (dir == top && f.name in typeFolders) return@forEach
                out.addAll(collectFiles(f, true, top))
            }
        }
        return out
    }

    private fun uniqueTarget(target: File): File {
        if (!target.exists()) return target
        val base = target.nameWithoutExtension
        val ext = if (target.extension.isEmpty()) "" else ".${target.extension}"
        var i = 1
        while (true) {
            val c = File(target.parentFile, "${base}_$i$ext")
            if (!c.exists()) return c
            i++
        }
    }

    private fun run(dryRun: Boolean) {
        if (!hasPermission()) { askPermissionIfNeeded(); return }
        val folder = File(pathInput.text.toString().trim())
        if (!folder.isDirectory) { toast("Folder not found: ${folder.path}"); return }
        val includeSub = subfolderCheck.isChecked

        setBusy(true)
        log(if (dryRun) "PREVIEW (nothing is moved)\n" else "ARRANGING...\n", clear = true)

        Thread {
            val months = arrayOf("January", "February", "March", "April", "May", "June", "July",
                "August", "September", "October", "November", "December")
            val files = collectFiles(folder, includeSub, folder)
            val counts = sortedMapOf<String, Int>()
            val moves = mutableListOf<Move>()
            var failed = 0
            val cal = Calendar.getInstance()

            for (f in files) {
                val type = typeOf(f)
                cal.timeInMillis = dateOf(f)
                val y = cal.get(Calendar.YEAR)
                val m = cal.get(Calendar.MONTH)
                val monthFolder = String.format(Locale.US, "%02d-%s", m + 1, months[m])
                val destDir = File(folder, "$type/$y/$monthFolder")
                if (f.parentFile == destDir) continue                 // already in place
                counts[type] = (counts[type] ?: 0) + 1

                if (dryRun) {
                    log("${f.name}  →  $type/$y/$monthFolder")
                    continue
                }
                destDir.mkdirs()
                val target = uniqueTarget(File(destDir, f.name))
                val ok = f.renameTo(target) || (try {
                    f.copyTo(target); f.delete(); true
                } catch (_: Exception) { false })
                if (ok) {
                    moves.add(Move(f, target))
                    log("✓ ${f.name}  →  $type/$y/$monthFolder")
                } else {
                    failed++
                    log("✗ Could not move ${f.name}")
                }
            }

            if (!dryRun && moves.isNotEmpty()) {
                File(folder, undoFileName).writeText(
                    moves.joinToString("\n") { "${it.to.absolutePath}\t${it.from.absolutePath}" })
            }

            val summary = buildString {
                append("\n——— Summary ———\n")
                if (counts.isEmpty()) append("Nothing to arrange. All files are already in place.\n")
                counts.forEach { (t, n) -> append("$t: $n\n") }
                if (dryRun) append("Tap Arrange to move these files.")
                else append("Moved ${moves.size} files" + if (failed > 0) ", $failed failed." else ".")
            }
            log(summary)
            ui.post { setBusy(false) }
        }.start()
    }

    private fun undo() {
        if (!hasPermission()) { askPermissionIfNeeded(); return }
        val folder = File(pathInput.text.toString().trim())
        val undoFile = File(folder, undoFileName)
        if (!undoFile.exists()) { toast("Nothing to undo in this folder"); return }

        setBusy(true)
        log("UNDOING last arrange...\n", clear = true)
        Thread {
            var back = 0
            undoFile.readLines().forEach { line ->
                val parts = line.split("\t")
                if (parts.size != 2) return@forEach
                val now = File(parts[0]); val orig = File(parts[1])
                if (now.exists()) {
                    orig.parentFile?.mkdirs()
                    val dest = uniqueTarget(orig)
                    if (now.renameTo(dest)) {
                        back++
                        // remove now-empty Year/Month/Type folders up to the main folder
                        var d = now.parentFile
                        while (d != null && d != folder && d.listFiles()?.isEmpty() == true) {
                            d.delete(); d = d.parentFile
                        }
                    }
                }
            }
            undoFile.delete()
            typeFolders.forEach { deleteEmptyDirs(File(folder, it)) }
            log("Moved $back files back to where they were.")
            ui.post { setBusy(false) }
        }.start()
    }

    // ---------- Compress ----------
    private fun compressMenu() {
        if (!hasPermission()) { askPermissionIfNeeded(); return }
        val folder = File(pathInput.text.toString().trim())
        if (!folder.isDirectory) { toast("Folder not found: ${folder.path}"); return }
        AlertDialog.Builder(this)
            .setTitle("Compress \"${folder.name}\"")
            .setItems(arrayOf(
                "Make one ZIP file (to send / upload)",
                "Smaller photos – Medium (good for reports, ~300 KB each)",
                "Smaller photos – Small (for WhatsApp/email, ~100 KB each)"
            )) { _, i ->
                when (i) {
                    0 -> zipFolder(folder)
                    1 -> shrinkPhotos(folder, maxSide = 1600, quality = 75)
                    else -> shrinkPhotos(folder, maxSide = 1024, quality = 60)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(java.util.Date())

    private fun allFiles(dir: File): List<File> =
        (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }.flatMap {
            if (it.isDirectory) allFiles(it) else listOf(it)
        }

    /** ZIP of the whole folder (with all subfolders), saved next to the folder. */
    private fun zipFolder(folder: File) {
        setBusy(true)
        log("Making ZIP of ${folder.name}...\n", clear = true)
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
                val before = files.sumOf { it.length() }
                log("\n✓ Done: ${files.size} files\n${size(before)} → ${size(out.length())}\nSaved as:\n${out.absolutePath}")
            } catch (e: Exception) {
                out.delete()
                log("✗ Failed: ${e.message}")
            }
            ui.post { setBusy(false) }
        }.start()
    }

    /** Smaller copies of every photo into "<folder>_compressed", same subfolders, date & GPS kept. */
    private fun shrinkPhotos(folder: File, maxSide: Int, quality: Int) {
        setBusy(true)
        log("Making smaller copies of photos...\n(originals are not changed)\n", clear = true)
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
                    if (!isPhoto) {
                        f.copyTo(dest, overwrite = true)          // PDFs etc. copied as they are
                    } else {
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(f.absolutePath, bounds)
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
                        var bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath,
                            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                            ?: throw Exception("cannot read")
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

                        // keep "date taken" and GPS so before/after matching still works
                        if (oldExif != null) try {
                            val newExif = ExifInterface(dest.absolutePath)
                            keepTags.forEach { t -> oldExif.getAttribute(t)?.let { newExif.setAttribute(t, it) } }
                            newExif.saveAttributes()
                        } catch (_: Exception) { }
                    }
                    dest.setLastModified(f.lastModified())
                    after += dest.length(); done++
                } catch (e: Exception) {
                    failed++; log("✗ ${f.name}: ${e.message}")
                }
                if (i % 10 == 0) log("  ${i + 1} / ${files.size}")
            }
            log("\n✓ Done: $done files" + (if (failed > 0) ", $failed failed" else "") +
                "\n${size(before)} → ${size(after)}\nSaved in:\n${outRoot.absolutePath}")
            ui.post { setBusy(false) }
        }.start()
    }

    private fun size(b: Long): String = when {
        b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1L shl 20).toDouble())
        else -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    }

    private fun deleteEmptyDirs(dir: File) {
        if (!dir.isDirectory) return
        dir.listFiles()?.filter { it.isDirectory }?.forEach { deleteEmptyDirs(it) }
        if (dir.listFiles()?.isEmpty() == true) dir.delete()
    }

    // ---------- Helpers ----------
    private fun log(msg: String, clear: Boolean = false) = ui.post {
        if (clear) logView.text = ""
        logView.append(msg + "\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setBusy(busy: Boolean) = buttons.forEach { it.isEnabled = !busy }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
