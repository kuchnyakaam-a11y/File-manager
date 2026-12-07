package com.mnm.filearranger

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Typeface
import android.media.ExifInterface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Work-photo sorter.
 * Shows each photo; you tap the work type, then Before / During / After.
 * Photos of the same structure are matched by GPS (within 50 m) and get the same code:
 *   Check Dam/CheckDam-003 Kasol Nala/CheckDam-003_1-Before_2026-10-03.jpg
 *   Check Dam/CheckDam-003 Kasol Nala/CheckDam-003_3-After_2026-12-07.jpg
 */
class SortPhotosActivity : Activity() {

    companion object {
        const val EXTRA_FOLDER = "folder"
        private const val PREFS = "work_types"
        private const val KEY = "list"
        private val DEFAULT_TYPES = listOf(
            "Check Dam", "Crate Wall", "Drain", "Plantation", "Retaining Wall", "Other Work")
        private val PHOTO_EXT = setOf("jpg", "jpeg", "png", "heic", "heif", "webp")
        private const val UNDO_FILE = ".file_arranger_undo.txt"
    }

    private lateinit var folder: File
    private lateinit var image: ImageView
    private lateinit var info: TextView
    private lateinit var buttonArea: LinearLayout
    private var photos = mutableListOf<File>()
    private var index = 0
    private val history = mutableListOf<Pair<File, File>>()   // from -> to, for "Back"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folder = File(intent.getStringExtra(EXTRA_FOLDER) ?: "")
        title = "Sort work photos"

        photos = (folder.listFiles() ?: emptyArray())
            .filter { it.isFile && !it.name.startsWith(".") &&
                    it.extension.lowercase(Locale.ROOT) in PHOTO_EXT }
            .sortedBy { dateOf(it) }
            .toMutableList()

        buildUi()
        show()
    }

    // ---------- Work types (saved on the phone, editable) ----------
    private fun workTypes(): List<String> {
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY, null)
        return saved?.split("|")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: DEFAULT_TYPES
    }

    private fun editWorkTypes() {
        val input = EditText(this).apply {
            setText(workTypes().joinToString("\n"))
            minLines = 6
            gravity = Gravity.TOP
        }
        AlertDialog.Builder(this)
            .setTitle("Work types (one per line)")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val list = input.text.toString().lines()
                    .map { it.trim().replace("/", "-") }.filter { it.isNotEmpty() }
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY, list.joinToString("|")).apply()
                buildTypeButtons()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- UI ----------
    private fun buildUi() {
        val pad = (12 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        info = TextView(this).apply { textSize = 14f; setTypeface(typeface, Typeface.BOLD) }
        root.addView(info)

        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(image, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        buttonArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(buttonArea)

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val back = Button(this).apply { text = "↶ Back"; setOnClickListener { goBack() } }
        val skip = Button(this).apply { text = "Skip →"; setOnClickListener { index++; show() } }
        val edit = Button(this).apply { text = "Edit types"; setOnClickListener { editWorkTypes() } }
        listOf(back, skip, edit).forEach { bottom.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        root.addView(bottom)

        setContentView(root)
        buildTypeButtons()
    }

    private fun buildTypeButtons() {
        buttonArea.removeAllViews()
        var row: LinearLayout? = null
        workTypes().forEachIndexed { i, t ->
            if (i % 2 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                buttonArea.addView(row)
            }
            row!!.addView(Button(this).apply {
                text = t
                isAllCaps = false
                setOnClickListener { sortCurrent(t) }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        // keep the last row even
        if (workTypes().size % 2 == 1) row?.addView(TextView(this), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun show() {
        if (index >= photos.size) {
            image.setImageBitmap(null)
            info.text = "All done! ${history.size} photos sorted.\nPress back to return."
            buttonArea.isEnabled = false
            return
        }
        val f = photos[index]
        val d = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH).format(Date(dateOf(f)))
        info.text = "Photo ${index + 1} of ${photos.size}   •   $d\n${f.name}"
        image.setImageBitmap(loadPreview(f))
    }

    // ---------- Works register (each structure = one "work", e.g. CheckDam-003) ----------
    private data class Work(val code: String, val type: String, val lat: Double?, val lon: Double?, val site: String) {
        val folderName get() = if (site.isBlank()) code else "$code $site"
    }
    private val registerFile get() = File(folder, ".work_register.txt")

    private fun loadWorks(): MutableList<Work> =
        if (!registerFile.exists()) mutableListOf()
        else registerFile.readLines().mapNotNull { l ->
            val p = l.split("\t")
            if (p.size < 5) null
            else Work(p[0], p[1], p[2].toDoubleOrNull(), p[3].toDoubleOrNull(), p[4])
        }.toMutableList()

    private fun addWork(w: Work) =
        registerFile.appendText("${w.code}\t${w.type}\t${w.lat ?: ""}\t${w.lon ?: ""}\t${w.site}\n")

    private fun gpsOf(f: File): DoubleArray? = try {
        val ll = FloatArray(2)
        if (ExifInterface(f.absolutePath).getLatLong(ll)) doubleArrayOf(ll[0].toDouble(), ll[1].toDouble()) else null
    } catch (_: Exception) { null }

    private fun metres(a: DoubleArray, lat: Double, lon: Double): Float {
        val r = FloatArray(1)
        android.location.Location.distanceBetween(a[0], a[1], lat, lon, r)
        return r[0]
    }

    // ---------- Sorting: 1) work type  2) Before/During/After  3) which work ----------
    private fun sortCurrent(workType: String) {
        if (index >= photos.size) return
        val stages = arrayOf("1-Before", "2-During", "3-After")
        AlertDialog.Builder(this)
            .setTitle("$workType — which stage?")
            .setItems(arrayOf("Before", "During", "After")) { _, i -> chooseWork(workType, stages[i]) }
            .show()
    }

    private fun chooseWork(type: String, stage: String) {
        val f = photos[index]
        val gps = gpsOf(f)
        val works = loadWorks().filter { it.type == type }

        // Auto-match: same work type, photo taken within 50 m
        val nearby = if (gps == null) emptyList() else works
            .filter { it.lat != null && it.lon != null }
            .map { it to metres(gps, it.lat!!, it.lon!!) }
            .filter { it.second <= 50f }
            .sortedBy { it.second }

        if (nearby.size == 1) {
            val (w, d) = nearby[0]
            Toast.makeText(this, "Matched with ${w.folderName} (${d.toInt()} m away)", Toast.LENGTH_SHORT).show()
            moveTo(w, stage)
            return
        }

        // Otherwise ask: nearby works first, then all others, then "New work"
        val ordered = nearby.map { it.first } + works.filter { w -> nearby.none { it.first == w } }
        val labels = ordered.map { w ->
            val d = nearby.firstOrNull { it.first == w }?.second
            if (d != null) "${w.folderName}  (${d.toInt()} m)" else w.folderName
        } + "➕ New work…"
        AlertDialog.Builder(this)
            .setTitle(if (gps == null) "No GPS in photo — pick the work" else "Which $type?")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i < ordered.size) moveTo(ordered[i], stage) else newWork(type, gps, stage)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun newWork(type: String, gps: DoubleArray?, stage: String) {
        val n = loadWorks().count { it.type == type } + 1
        val code = type.replace(" ", "") + String.format(Locale.US, "-%03d", n)
        val input = EditText(this).apply { hint = "Site / beat name (optional), e.g. Kasol Nala" }
        AlertDialog.Builder(this)
            .setTitle("New work: $code")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val site = input.text.toString().trim().replace(Regex("[/\\\\:*?\"<>|\\t]"), "-")
                val w = Work(code, type, gps?.get(0), gps?.get(1), site)
                addWork(w)
                moveTo(w, stage)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Folder: <Type>/<Code Site>/   Name: <Code>_<n-Stage>_<yyyy-MM-dd>.jpg  */
    private fun moveTo(w: Work, stage: String) {
        val f = photos[index]
        val destDir = File(folder, "${w.type}/${w.folderName}")
        destDir.mkdirs()
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(dateOf(f)))
        val ext = f.extension.lowercase(Locale.ROOT)
        val target = unique(File(destDir, "${w.code}_${stage}_$date.$ext"))

        if (f.renameTo(target)) {
            history.add(f to target)
            File(folder, UNDO_FILE).appendText("${target.absolutePath}\t${f.absolutePath}\n")
            index++
            show()
        } else {
            Toast.makeText(this, "Could not move ${f.name}", Toast.LENGTH_LONG).show()
        }
    }

    private fun goBack() {
        if (history.isEmpty()) { if (index > 0) { index--; show() }; return }
        val (from, to) = history.removeAt(history.size - 1)
        if (to.renameTo(from)) {
            // remove that line from the undo file
            val uf = File(folder, UNDO_FILE)
            if (uf.exists()) uf.writeText(uf.readLines()
                .filter { it.isNotBlank() && it != "${to.absolutePath}\t${from.absolutePath}" }
                .joinToString("\n", postfix = "\n"))
            index = photos.indexOf(from).coerceAtLeast(0)
            show()
        }
    }

    // ---------- Helpers ----------
    private fun unique(t: File): File {
        if (!t.exists()) return t
        var i = 1
        while (true) {
            val c = File(t.parentFile, "${t.nameWithoutExtension}_$i.${t.extension}")
            if (!c.exists()) return c
            i++
        }
    }

    private fun dateOf(f: File): Long {
        try {
            val exif = ExifInterface(f.absolutePath)
            val s = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            if (s != null) SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.let { return it.time }
        } catch (_: Exception) { }
        return f.lastModified()
    }

    /** Load a small, correctly rotated preview so big camera photos don't crash the app. */
    private fun loadPreview(f: File): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        val deg = when (ExifInterface(f.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (bmp != null && deg != 0f)
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
        else bmp
    } catch (_: Exception) { null }
}
