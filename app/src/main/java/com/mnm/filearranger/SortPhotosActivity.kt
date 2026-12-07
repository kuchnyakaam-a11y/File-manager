package com.mnm.filearranger

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.ExifInterface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Work-photo sorter with automatic detection.
 *
 * For every photo the app guesses:
 *   1. WHICH WORK  – GPS: within 50 m of a work already sorted = same structure.
 *   2. WORK TYPE   – from the place (GPS), or from what is in the photo: the phone's
 *                    offline image recognition, which LEARNS from the photos you sort.
 *   3. STAGE       – Before / During / After, guessed from the date.
 * If it is sure, "Auto-sort" moves the photo by itself. If not, it shows the photo and asks.
 *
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
        private val STAGES = listOf("1-Before", "2-During", "3-After")
        private const val UNDO_FILE = ".file_arranger_undo.txt"
        private const val SAME_PLACE_M = 50f
        private const val MIN_EXAMPLES = 3       // photos of a type needed before it guesses by look
    }

    private lateinit var folder: File
    private lateinit var image: ImageView
    private lateinit var info: TextView
    private lateinit var guessView: TextView
    private lateinit var okBtn: Button
    private lateinit var autoBtn: Button
    private lateinit var buttonArea: LinearLayout
    private var photos = mutableListOf<File>()
    private var index = 0
    private val history = mutableListOf<Pair<File, File>>()
    private val ui = Handler(Looper.getMainLooper())

    private val labeler by lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.2f).build())
    }
    private val labelCache = java.util.concurrent.ConcurrentHashMap<String, Map<String, Float>>()
    private var currentGuess: Guess? = null

    private data class Work(val code: String, val type: String, val lat: Double?, val lon: Double?, val site: String) {
        val folderName get() = if (site.isBlank()) code else "$code $site"
    }
    private data class Guess(
        val type: String?, val work: Work?, val newWork: Boolean, val stage: String,
        val sure: Boolean, val reason: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folder = File(intent.getStringExtra(EXTRA_FOLDER) ?: "")
        photos = (folder.listFiles() ?: emptyArray())
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase(Locale.ROOT) in PHOTO_EXT }
            .sortedBy { dateOf(it) }
            .toMutableList()
        buildUi()
        show()
    }

    // =====================================================================
    //  UI
    // =====================================================================
    private fun buildUi() {
        val c = this
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(Ui.header(this, "Sort work photos", "Auto-detect work, stage and site • stamped copies for reports") { finish() })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10))
        }

        autoBtn = Ui.button(this, "Auto-sort all  (asks only when unsure)", R.drawable.ic_bolt, Ui.Style.FILLED,
            Color.parseColor("#E08E00"))
        autoBtn.setOnClickListener { autoSortAll() }
        body.addView(autoBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        info = TextView(this).apply {
            textSize = 12f; setTextColor(Ui.MUTED); setPadding(Ui.dp(c, 2), Ui.dp(c, 8), 0, Ui.dp(c, 6))
        }
        body.addView(info)

        image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = Ui.rounded(c, Color.parseColor("#263238"), 16)
            clipToOutline = true
        }
        body.addView(image, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val guessCard = Ui.card(this)
        guessView = TextView(this).apply { textSize = 15f; setTextColor(Ui.TEXT); setTypeface(typeface, Typeface.BOLD) }
        guessCard.addView(guessView)
        okBtn = Ui.button(this, "Correct – move it", R.drawable.ic_check, Ui.Style.FILLED)
        okBtn.setOnClickListener { currentGuess?.let { acceptGuess(it) } }
        guessCard.addView(okBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.dp(c, 10) })
        guessCard.addView(Ui.hint(this, "Wrong? Tap the right work type:").apply { setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 4)) })
        buttonArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        guessCard.addView(buttonArea)
        body.addView(guessCard, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = Ui.dp(c, 10) })

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Ui.dp(c, 10), 0, 0) }
        val back = Ui.button(this, "Back", R.drawable.ic_undo, Ui.Style.OUTLINED).apply { setOnClickListener { goBack() } }
        val skip = Ui.button(this, "Skip", R.drawable.ic_skip, Ui.Style.OUTLINED).apply { setOnClickListener { index++; show() } }
        val edit = Ui.button(this, "Types", R.drawable.ic_edit, Ui.Style.SOFT).apply { setOnClickListener { editWorkTypes() } }
        listOf(back, skip, edit).forEachIndexed { i, v ->
            bottom.addView(v, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = Ui.dp(c, 8) })
        }
        body.addView(bottom)

        root.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        buildTypeButtons()
    }

    private fun buildTypeButtons() {
        buttonArea.removeAllViews()
        var row: LinearLayout? = null
        val types = workTypes()
        types.forEachIndexed { i, t ->
            if (i % 3 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Ui.dp(this@SortPhotosActivity, 4), 0, 0) }
                buttonArea.addView(row)
            }
            row!!.addView(Ui.button(this, t, null, Ui.Style.SOFT).apply {
                textSize = 12.5f; minHeight = Ui.dp(this@SortPhotosActivity, 42)
                setPadding(Ui.dp(this@SortPhotosActivity, 4), 0, Ui.dp(this@SortPhotosActivity, 4), 0)
                setOnClickListener { sortManually(t) }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                if (i % 3 > 0) marginStart = Ui.dp(this@SortPhotosActivity, 6)
            })
        }
        val rem = types.size % 3
        if (rem != 0) repeat(3 - rem) {
            row?.addView(TextView(this), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(this@SortPhotosActivity, 6) })
        }
    }

    private fun show() {
        currentGuess = null
        if (index >= photos.size) {
            image.setImageBitmap(null)
            info.text = ""
            guessView.text = "All done! ${history.size} photos sorted.\nPress back to return."
            okBtn.isEnabled = false; okBtn.alpha = 0.5f
            return
        }
        val f = photos[index]
        val d = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH).format(Date(dateOf(f)))
        info.text = "Photo ${index + 1} of ${photos.size}  •  $d\n${f.name}"
        image.setImageBitmap(loadBitmap(f, 1600))
        guessView.text = "🤖 Looking at the photo…"
        okBtn.isEnabled = false; okBtn.alpha = 0.5f

        val myIndex = index
        Thread {
            val g = guess(f)
            ui.post {
                if (index != myIndex) return@post
                currentGuess = g
                if (g.type == null) {
                    guessView.text = "🤔 Not sure – please tap the work type.\n(${g.reason})"
                    okBtn.isEnabled = false; okBtn.alpha = 0.5f
                } else {
                    val workTxt = g.work?.folderName ?: if (g.newWork) "new work" else "pick work"
                    val stageTxt = g.stage.substringAfter("-")
                    guessView.text = (if (g.sure) "🤖 " else "🤔 Maybe: ") +
                        "${g.type}  •  $workTxt  •  $stageTxt\n(${g.reason})"
                    okBtn.isEnabled = true; okBtn.alpha = 1f
                }
            }
        }.start()
    }

    // =====================================================================
    //  Automatic guessing
    // =====================================================================
    private fun guess(f: File): Guess {
        val gps = gpsOf(f)
        val works = loadWorks()
        val types = workTypes()

        // 1) Same place as a work already sorted?
        if (gps != null) {
            val near = works.filter { it.lat != null && it.lon != null && it.type in types }
                .map { it to metres(gps, it.lat!!, it.lon!!) }
                .filter { it.second <= SAME_PLACE_M }
                .sortedBy { it.second }
            val nearTypes = near.map { it.first.type }.distinct()
            if (near.isNotEmpty() && (nearTypes.size == 1 || near.size == 1 ||
                        near[1].second > near[0].second * 2)) {
                val w = near[0].first
                return Guess(w.type, w, false, stageFor(w, f), true,
                    "same place as ${w.code}, ${near[0].second.toInt()} m")
            }
            if (near.size > 1) {
                // several different works here – use the look of the photo to choose
                val (vt, _, _) = visualGuess(f)
                val pick = near.firstOrNull { it.first.type == vt }?.first
                if (pick != null) return Guess(pick.type, pick, false, stageFor(pick, f), false,
                    "${near.size} works at this place – looks like ${pick.type}")
                val w = near[0].first
                return Guess(w.type, w, false, stageFor(w, f), false,
                    "${near.size} works at this place – please check")
            }
        }

        // 2) Not near any known work: guess the type from what is in the photo
        val (vt, conf, why) = visualGuess(f)
        if (vt == null) return Guess(null, null, false, STAGES[0], false, why)
        return if (gps != null) {
            // new place + sure type = new work, Before stage
            Guess(vt, null, true, STAGES[0], conf, why + " • new place")
        } else {
            Guess(vt, null, false, STAGES[0], false, "$why • photo has no GPS, pick the work")
        }
    }

    /** Learns from your sorted photos: compares this photo's image labels with saved examples. */
    private fun visualGuess(f: File): Triple<String?, Boolean, String> {
        val me = labelsOf(f)
        if (me.isEmpty()) return Triple(null, false, "could not read photo")
        val ex = loadExamples().filter { it.first in workTypes() }
        if (ex.isEmpty()) return Triple(null, false, "still learning – sort a few photos of each type")

        val scored = ex.map { it.first to cosine(me, it.second) }.sortedByDescending { it.second }.take(7)
        val byType = scored.groupBy { it.first }.mapValues { e -> e.value.sumOf { it.second.toDouble() } }
        val total = byType.values.sum()
        val best = byType.maxByOrNull { it.value } ?: return Triple(null, false, "still learning")
        val share = if (total > 0) best.value / total else 0.0
        val bestSim = scored.firstOrNull { it.first == best.key }?.second ?: 0f
        val count = ex.count { it.first == best.key }

        val sure = count >= MIN_EXAMPLES && bestSim >= 0.6f && share >= 0.7
        val pct = (share * 100).toInt()
        return when {
            bestSim < 0.35f -> Triple(null, false, "doesn't look like any type learned so far")
            sure -> Triple(best.key, true, "looks like ${best.key} ($pct%)")
            else -> Triple(best.key, false, "looks a bit like ${best.key} ($pct%)" +
                    if (count < MIN_EXAMPLES) ", only $count examples learned" else "")
        }
    }

    /** Before / During / After from the dates of photos already in that work's folder. */
    private fun stageFor(w: Work, f: File): String {
        val dir = File(folder, "${w.type}/${w.folderName}")
        val rx = Regex("_(\\d-[A-Za-z]+)_(\\d{4}-\\d{2}-\\d{2})")
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val existing = (dir.listFiles() ?: emptyArray()).mapNotNull { file ->
            rx.find(file.name)?.let { m -> m.groupValues[1] to (fmt.parse(m.groupValues[2])?.time ?: 0L) }
        }
        if (existing.isEmpty()) return STAGES[0]
        val myDate = dateOf(f)
        val last = existing.maxByOrNull { it.second }!!
        val days = abs(myDate - last.second) / 86_400_000L
        return when {
            days <= 2 -> last.first                                   // same visit
            myDate < last.second -> STAGES[0]                         // older photo
            last.first == STAGES[0] && days < 30 -> STAGES[1]         // soon after start
            else -> STAGES[2]
        }
    }

    private fun labelsOf(f: File): Map<String, Float> = labelCache.getOrPut(f.absolutePath) {
        try {
            val bmp = loadBitmap(f, 640) ?: return@getOrPut emptyMap()
            val res = Tasks.await(labeler.process(InputImage.fromBitmap(bmp, 0)))
            res.associate { it.text to it.confidence }
        } catch (_: Exception) { emptyMap() }
    }

    private fun cosine(a: Map<String, Float>, b: Map<String, Float>): Float {
        var dot = 0.0; var na = 0.0; var nb = 0.0
        a.forEach { (k, v) -> na += v * v; b[k]?.let { dot += v * it } }
        b.values.forEach { nb += it * it }
        return if (na == 0.0 || nb == 0.0) 0f else (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }

    // ---------- learned examples (kept in the app, used for all folders) ----------
    private val examplesFile get() = File(filesDir, "learned_examples.txt")

    private fun loadExamples(): List<Pair<String, Map<String, Float>>> =
        if (!examplesFile.exists()) emptyList()
        else examplesFile.readLines().mapNotNull { line ->
            val p = line.split("\t")
            if (p.size != 2) null
            else p[0] to p[1].split(";").mapNotNull { kv ->
                val i = kv.lastIndexOf('='); if (i <= 0) null
                else kv.substring(0, i) to (kv.substring(i + 1).toFloatOrNull() ?: return@mapNotNull null)
            }.toMap()
        }

    private fun learn(type: String, f: File) {
        val l = labelCache[f.absolutePath] ?: return
        if (l.isEmpty()) return
        examplesFile.appendText("$type\t" + l.entries.joinToString(";") { "${it.key.replace(";", " ")}=${it.value}" } + "\n")
    }

    // =====================================================================
    //  Auto-sort everything
    // =====================================================================
    private fun autoSortAll() {
        if (index >= photos.size) return
        autoBtn.isEnabled = false; okBtn.isEnabled = false
        guessView.text = "⚡ Auto-sorting…"
        val todo = photos.subList(index, photos.size).toList()
        Thread {
            val unsure = mutableListOf<File>()
            var moved = 0
            todo.forEachIndexed { i, f ->
                ui.post { info.text = "Checking ${i + 1} of ${todo.size}…\n${f.name}" }
                val g = guess(f)
                if (g.sure && g.type != null && (g.work != null || g.newWork)) {
                    val w = g.work ?: createWork(g.type, gpsOf(f), "")
                    val t = moveFile(f, w, g.stage)
                    if (t != null) {
                        moved++
                        synchronized(history) { history.add(f to t) }
                        if (g.work != null) learn(g.type, f)    // place-confirmed: safe to learn from
                    } else unsure.add(f)
                } else unsure.add(f)
            }
            ui.post {
                photos = unsure; index = 0
                autoBtn.isEnabled = true
                Toast.makeText(this, "Moved $moved automatically. ${unsure.size} need your check.",
                    Toast.LENGTH_LONG).show()
                show()
            }
        }.start()
    }

    // =====================================================================
    //  Manual / confirm
    // =====================================================================
    private fun acceptGuess(g: Guess) {
        val type = g.type ?: return
        val f = photos[index]
        when {
            g.work != null -> doMove(g.work, g.stage, type)
            g.newWork -> askStage(type, g.stage) { stage -> doMove(createWork(type, gpsOf(f), ""), stage, type) }
            else -> askStage(type, g.stage) { stage -> chooseWork(type, stage) }
        }
    }

    private fun sortManually(type: String) {
        if (index >= photos.size) return
        askStage(type, null) { stage -> chooseWork(type, stage) }
    }

    private fun askStage(type: String, suggested: String?, then: (String) -> Unit) {
        val names = arrayOf("Before", "During", "After")
        val sel = STAGES.indexOf(suggested)
        AlertDialog.Builder(this)
            .setTitle("$type — which stage?")
            .setSingleChoiceItems(names, sel) { d, i -> d.dismiss(); then(STAGES[i]) }
            .apply { if (sel >= 0) setPositiveButton("OK (${names[sel]})") { _, _ -> then(STAGES[sel]) } }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseWork(type: String, stage: String) {
        val f = photos[index]
        val gps = gpsOf(f)
        val works = loadWorks().filter { it.type == type }
        val nearby = if (gps == null) emptyList() else works
            .filter { it.lat != null && it.lon != null }
            .map { it to metres(gps, it.lat!!, it.lon!!) }
            .filter { it.second <= SAME_PLACE_M }.sortedBy { it.second }
        if (nearby.size == 1) { doMove(nearby[0].first, stage, type); return }

        val ordered = nearby.map { it.first } + works.filter { w -> nearby.none { it.first == w } }
        val labels = ordered.map { w ->
            val d = nearby.firstOrNull { it.first == w }?.second
            if (d != null) "${w.folderName}  (${d.toInt()} m)" else w.folderName
        } + "➕ New work…"
        AlertDialog.Builder(this)
            .setTitle(if (gps == null) "No GPS in photo — pick the work" else "Which $type?")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i < ordered.size) doMove(ordered[i], stage, type) else newWorkDialog(type, gps, stage)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun newWorkDialog(type: String, gps: DoubleArray?, stage: String) {
        val input = EditText(this).apply { hint = "Site / beat name (optional), e.g. Kasol Nala" }
        AlertDialog.Builder(this)
            .setTitle("New $type")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val site = input.text.toString().trim().replace(Regex("[/\\\\:*?\"<>|\\t]"), "-")
                doMove(createWork(type, gps, site), stage, type)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Move current photo; you confirmed the type, so the app learns from it. */
    private fun doMove(w: Work, stage: String, type: String) {
        val f = photos[index]
        val t = moveFile(f, w, stage)
        if (t == null) { Toast.makeText(this, "Could not move ${f.name}", Toast.LENGTH_LONG).show(); return }
        learn(type, f)
        history.add(f to t)
        index++
        show()
    }

    private fun goBack() {
        if (history.isEmpty()) { if (index > 0) { index--; show() }; return }
        val (from, to) = history.removeAt(history.size - 1)
        stampedFileOf(to).delete()
        if (to.renameTo(from)) {
            val uf = File(folder, UNDO_FILE)
            if (uf.exists()) uf.writeText(uf.readLines()
                .filter { it.isNotBlank() && it != "${to.absolutePath}\t${from.absolutePath}" }
                .joinToString("\n", postfix = "\n"))
            if (from !in photos) photos.add(index.coerceAtMost(photos.size), from)
            index = photos.indexOf(from).coerceAtLeast(0)
            show()
        }
    }

    // =====================================================================
    //  Works register + moving files
    // =====================================================================
    private val registerFile get() = File(folder, ".work_register.txt")

    @Synchronized
    private fun loadWorks(): MutableList<Work> =
        if (!registerFile.exists()) mutableListOf()
        else registerFile.readLines().mapNotNull { l ->
            val p = l.split("\t")
            if (p.size < 5) null else Work(p[0], p[1], p[2].toDoubleOrNull(), p[3].toDoubleOrNull(), p[4])
        }.toMutableList()

    @Synchronized
    private fun createWork(type: String, gps: DoubleArray?, site: String): Work {
        val n = loadWorks().count { it.type == type } + 1
        val code = type.replace(" ", "") + String.format(Locale.US, "-%03d", n)
        val w = Work(code, type, gps?.get(0), gps?.get(1), site)
        registerFile.appendText("${w.code}\t${w.type}\t${w.lat ?: ""}\t${w.lon ?: ""}\t${w.site}\n")
        return w
    }

    /** <Type>/<Code Site>/<Code>_<n-Stage>_<yyyy-MM-dd>.jpg */
    private fun moveFile(f: File, w: Work, stage: String): File? {
        val destDir = File(folder, "${w.type}/${w.folderName}")
        destDir.mkdirs()
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(dateOf(f)))
        val target = unique(File(destDir, "${w.code}_${stage}_$date.${f.extension.lowercase(Locale.ROOT)}"))
        if (!f.renameTo(target)) return null
        synchronized(this) { File(folder, UNDO_FILE).appendText("${target.absolutePath}\t${f.absolutePath}\n") }
        labelCache[target.absolutePath] = labelCache[f.absolutePath] ?: emptyMap()
        Thread { stampCopy(target, w, stage) }.start()
        return target
    }

    private fun stampedFileOf(photo: File) = File(photo.parentFile, "Stamped/${photo.nameWithoutExtension}_stamped.jpg")

    /**
     * Report copy with a stamp: work, site, stage, date-time and GPS written at the bottom.
     * Saved in <work folder>/Stamped/ – the original photo is not changed.
     */
    private fun stampCopy(src: File, w: Work, stage: String) {
        try {
            val base = loadBitmap(src, 2000) ?: return
            val bmp = base.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(bmp)
            val gps = gpsOf(src)
            val date = SimpleDateFormat("dd-MM-yyyy  hh:mm a", Locale.ENGLISH).format(Date(dateOf(src)))
            val lines = listOf(
                "${w.type}  •  ${w.folderName}",
                "Stage: ${stage.substringAfter("-")}     $date",
                if (gps != null) String.format(Locale.US, "Lat %.6f   Long %.6f", gps[0], gps[1]) else "GPS: not available"
            )
            val ts = maxOf(bmp.width, bmp.height) / 42f
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = ts; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(ts / 8, 0f, 0f, Color.BLACK)
            }
            val lineH = ts * 1.35f
            val boxH = lineH * lines.size + ts * 0.9f
            canvas.drawRect(0f, bmp.height - boxH, bmp.width.toFloat(), bmp.height.toFloat(),
                Paint().apply { color = Color.argb(150, 0, 0, 0) })
            canvas.drawRect(0f, bmp.height - boxH, ts * 0.25f, bmp.height.toFloat(),
                Paint().apply { color = Color.parseColor("#FFB300") })
            lines.forEachIndexed { i, l ->
                canvas.drawText(l, ts * 0.8f, bmp.height - boxH + ts * 0.45f + lineH * (i + 1) - ts * 0.3f, text)
            }
            val out = stampedFileOf(src)
            out.parentFile?.mkdirs()
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            try {   // keep date taken + GPS in the stamped copy too
                val o = ExifInterface(src.absolutePath); val n = ExifInterface(out.absolutePath)
                listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME,
                    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                    ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF)
                    .forEach { t -> o.getAttribute(t)?.let { n.setAttribute(t, it) } }
                n.saveAttributes()
            } catch (_: Exception) { }
            out.setLastModified(src.lastModified())
            bmp.recycle()
        } catch (_: Throwable) { }
    }

    // ---------- Work types ----------
    private fun workTypes(): List<String> {
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY, null)
        return saved?.split("|")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: DEFAULT_TYPES
    }

    private fun editWorkTypes() {
        val input = EditText(this).apply { setText(workTypes().joinToString("\n")); minLines = 6; gravity = Gravity.TOP }
        AlertDialog.Builder(this)
            .setTitle("Work types (one per line)")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val list = input.text.toString().lines().map { it.trim().replace("/", "-") }.filter { it.isNotEmpty() }
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY, list.joinToString("|")).apply()
                buildTypeButtons()
            }
            .setNeutralButton("Forget learning") { _, _ ->
                examplesFile.delete()
                Toast.makeText(this, "Learned examples cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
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

    private fun gpsOf(f: File): DoubleArray? = try {
        val ll = FloatArray(2)
        if (ExifInterface(f.absolutePath).getLatLong(ll)) doubleArrayOf(ll[0].toDouble(), ll[1].toDouble()) else null
    } catch (_: Exception) { null }

    private fun metres(a: DoubleArray, lat: Double, lon: Double): Float {
        val r = FloatArray(1)
        android.location.Location.distanceBetween(a[0], a[1], lat, lon, r)
        return r[0]
    }

    private fun dateOf(f: File): Long {
        try {
            val exif = ExifInterface(f.absolutePath)
            val s = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            if (s != null) SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.let { return it.time }
        } catch (_: Exception) { }
        return f.lastModified()
    }

    /** Small, correctly rotated bitmap so big camera photos don't crash the app. */
    private fun loadBitmap(f: File, maxSide: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        val deg = when (ExifInterface(f.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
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
