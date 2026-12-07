package com.mnm.filearranger

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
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
 * Example: Download/2026-12-08/Photos/People/IMG_1234.jpg
 *          Download/2026-12-08/PDF/APO.pdf
 */
class MainActivity : Activity() {

    // ---------- File type rules ----------
    private val typeMap: Map<String, String> = buildMap {
        listOf("jpg", "jpeg", "png", "heic", "heif", "webp", "gif", "bmp", "dng", "raw").forEach { put(it, "Photos") }
        listOf("mp4", "mkv", "3gp", "mov", "avi", "webm", "m4v", "wmv", "flv").forEach { put(it, "Videos") }
        listOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "amr", "flac", "wma").forEach { put(it, "Audio") }
        put("pdf", "PDF")
        listOf("doc", "docx", "odt", "rtf").forEach { put(it, "Word") }
        listOf("xls", "xlsx", "xlsm", "csv", "ods").forEach { put(it, "Excel") }
        listOf("ppt", "pptx", "odp").forEach { put(it, "PowerPoint") }
        listOf("txt", "md", "json", "xml").forEach { put(it, "Text") }
        listOf("kml", "kmz", "gpx", "shp", "geojson").forEach { put(it, "Maps (KML)") }
        listOf("zip", "rar", "7z", "tar", "gz").forEach { put(it, "Archives") }
        listOf("apk", "apks", "xapk").forEach { put(it, "Apps") }
        listOf("vcf").forEach { put(it, "Contacts") }
    }
    private val photoExt = setOf("jpg", "jpeg", "png", "heic", "heif", "webp", "dng")
    private val typeFolders = setOf("Photos", "Videos", "Audio", "Documents", "Archives", "Apps", "Others")
    private val dateFolderRx = Regex("\\d{4}(-\\d{2}){0,2}")

    // ---------- Photo categories: what the phone sees in the picture ----------
    private val categoryWords: List<Pair<String, Set<String>>> = listOf(
        "People" to setOf("Selfie", "Smile", "Beard", "Moustache", "Hair", "Baby", "Bride", "Crowd", "Team",
            "Dude", "Eyelash", "Child", "Person", "Face", "Groom", "Muscle", "Tattoo", "Gesture", "Lipstick",
            "Sitting", "Standing", "Dance", "Wedding", "Event", "Party", "Graduation", "Fun", "Glasses"),
        "Scenery" to setOf("Sky", "Cloud", "Mountain", "Lake", "River", "Waterfall", "Sunset", "Beach",
            "Snow", "Rock", "Himalayan", "Glacier", "Iceberg", "Desert", "Canyon", "Cliff", "Sea", "Ocean",
            "Valley", "Hill", "Landscape", "Horizon", "Rainbow", "Storm", "Lightning", "Waterway", "Pond"),
        "Plants & Trees" to setOf("Plant", "Flower", "Tree", "Leaf", "Garden", "Moss", "Petal", "Grass",
            "Forest", "Jungle", "Bamboo", "Bonsai", "Vegetable", "Lawn", "Field", "Wood"),
        "Animals" to setOf("Bird", "Dog", "Cat", "Horse", "Cattle", "Insect", "Butterfly", "Bear", "Monkey",
            "Goat", "Sheep", "Fish", "Reptile", "Snake", "Duck", "Pet", "Bull", "Deer", "Rabbit", "Penguin",
            "Shetland sheepdog", "Bee", "Spider", "Larva", "Crocodile", "Turtle"),
        "Food" to setOf("Food", "Cuisine", "Dish", "Fruit", "Bento", "Cake", "Bread", "Cookie", "Pizza",
            "Cheeseburger", "Hot dog", "Pasta", "Tea", "Coffee", "Drink", "Juice", "Wine", "Cappuccino", "Pie",
            "Sushi", "Soup", "Noodle", "Egg", "Dessert", "Candy", "Lunch", "Supper", "Breakfast"),
        "Buildings & Places" to setOf("Building", "Bridge", "Tower", "Skyscraper", "Church", "Castle",
            "Temple", "Monument", "Statue", "Dam", "Pier", "Factory", "House", "Room", "Stadium", "Shipwreck",
            "Interior design", "Couch", "Bathroom", "Kitchen", "Home good", "Road", "Street", "City"),
        "Vehicles" to setOf("Car", "Vehicle", "Bus", "Truck", "Tractor", "Motorcycle", "Bicycle", "Train",
            "Airplane", "Boat", "Wheel", "Tire", "Helmet", "Rafting", "Sled", "Racing", "Jet ski", "Skateboard"),
        "Documents & Screenshots" to setOf("Paper", "Poster", "Menu", "Receipt", "Newspaper", "Comics",
            "Text", "Document", "Screenshot", "Handwriting", "Calendar", "Book", "Notebook", "Font", "Paper towel"),
        "Phones & Gadgets" to setOf("Mobile phone", "Computer", "Laptop", "Television", "Camera", "Screen",
            "Keyboard", "Monitor", "Headphones", "Gadget", "Cell phone")
    )
    private val labeler by lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.5f).build())
    }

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
    private lateinit var categoryCheck: CheckBox
    private lateinit var dateSpinner: Spinner
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var buttons: List<View>
    private val ui = Handler(Looper.getMainLooper())

    private data class Move(val from: File, val to: File)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        askPermissionIfNeeded()
    }

    // ---------- UI (built in code, no XML needed) ----------
    private fun buildUi() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(Ui.header(this, "File Arranger", "Sort  •  Arrange  •  Compress"))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, Ui.dp(this@MainActivity, 24))
        }

        // ----- Card 1: folder -----
        val folderCard = Ui.card(this)
        folderCard.addView(Ui.sectionTitle(this, "Folder", R.drawable.ic_folder))
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, quickFolders.map { it.first })
            background = Ui.rounded(this@MainActivity, Ui.GREEN_LIGHT, 10)
            setPadding(Ui.dp(this@MainActivity, 8), 0, 0, 0)
        }
        folderCard.addView(spinner, LinearLayout.LayoutParams(MATCH_PARENT, Ui.dp(this, 46)))
        pathInput = EditText(this).apply {
            setText(File(root, "Download").absolutePath)
            textSize = 13f
            setTextColor(Ui.MUTED)
            isSingleLine = true
            background = Ui.rounded(this@MainActivity, Color.WHITE, 10, Ui.LINE)
            setPadding(Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 10))
        }
        folderCard.addView(pathInput, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@MainActivity, 8)
        })
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val rel = quickFolders[pos].second
                if (rel.isNotEmpty()) pathInput.setText(File(root, rel).absolutePath)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        body.addView(folderCard, Ui.cardParams(this))

        // ----- Card 2: arrange -----
        val arrangeCard = Ui.card(this)
        arrangeCard.addView(Ui.sectionTitle(this, "Arrange files", R.drawable.ic_arrange))
        arrangeCard.addView(Ui.hint(this, "Today's date  ›  File type  ›  Category\ne.g. 2026-12-08 › Photos › People,   2026-12-08 › PDF"))

        val dateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, Ui.dp(this@MainActivity, 4))
        }
        dateRow.addView(TextView(this).apply { text = "Date folder"; textSize = 14f; setTextColor(Ui.TEXT) })
        dateSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Today's date (when sorting)", "Each file's date", "Each file's month", "Each file's year"))
            background = Ui.rounded(this@MainActivity, Ui.GREEN_LIGHT, 10)
            setPadding(Ui.dp(this@MainActivity, 8), 0, 0, 0)
        }
        dateRow.addView(dateSpinner, LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f).apply {
            marginStart = Ui.dp(this@MainActivity, 12)
        })
        arrangeCard.addView(dateRow)

        categoryCheck = Ui.styleCheck(this, CheckBox(this).apply {
            text = "Find photo category (People, Scenery…)"; isChecked = true })
        arrangeCard.addView(categoryCheck)
        subfolderCheck = Ui.styleCheck(this, CheckBox(this).apply {
            text = "Include files inside subfolders"; isChecked = false })
        arrangeCard.addView(subfolderCheck)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, 0)
        }
        val previewBtn = Ui.button(this, "Preview", R.drawable.ic_preview, Ui.Style.OUTLINED)
        val arrangeBtn = Ui.button(this, "Arrange", R.drawable.ic_check, Ui.Style.FILLED)
        val undoBtn = Ui.button(this, "Undo", R.drawable.ic_undo, Ui.Style.SOFT, Ui.MUTED)
        listOf(previewBtn, arrangeBtn, undoBtn).forEachIndexed { i, b ->
            row.addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, if (i == 1) 1.3f else 1f).apply {
                if (i > 0) marginStart = Ui.dp(this@MainActivity, 8)
            })
        }
        arrangeCard.addView(row)
        body.addView(arrangeCard, Ui.cardParams(this))

        // ----- Tiles -----
        val workTile = Ui.tile(this, "Sort work photos", "Check Dam, Drain, Plantation… before / after",
            R.drawable.ic_camera, Color.parseColor("#E08E00"))
        workTile.setOnClickListener {
            if (!hasPermission()) { askPermissionIfNeeded(); return@setOnClickListener }
            val folder = File(pathInput.text.toString().trim())
            if (!folder.isDirectory) { toast("Folder not found: ${folder.path}"); return@setOnClickListener }
            startActivity(Intent(this, SortPhotosActivity::class.java)
                .putExtra(SortPhotosActivity.EXTRA_FOLDER, folder.absolutePath))
        }
        body.addView(workTile, Ui.cardParams(this))

        val compressTile = Ui.tile(this, "Compress folder", "ZIP file or smaller photos",
            R.drawable.ic_compress, Ui.TEAL)
        compressTile.setOnClickListener { compressMenu() }
        body.addView(compressTile, Ui.cardParams(this))

        // ----- Card 3: results -----
        val logCard = Ui.card(this)
        logCard.addView(Ui.sectionTitle(this, "Results", R.drawable.ic_log))
        logView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Ui.TEXT)
            text = "Tip: tap Preview first to see what will happen.\nNothing is moved until you tap Arrange."
        }
        logCard.addView(logView)
        body.addView(logCard, Ui.cardParams(this))

        logScroll = ScrollView(this).apply { addView(body); isFillViewport = true }
        page.addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        buttons = listOf(previewBtn, arrangeBtn, undoBtn, workTile, compressTile)

        previewBtn.setOnClickListener { run(dryRun = true) }
        arrangeBtn.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Arrange files?")
                .setMessage("Files will be moved into Date / Type / Category folders. You can Undo later.")
                .setPositiveButton("Arrange") { _, _ -> run(dryRun = false) }
                .setNegativeButton("Cancel", null)
                .show()
        }
        undoBtn.setOnClickListener { undo() }

        setContentView(page)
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
                if (dir == top && (f.name in typeFolders || f.name.matches(dateFolderRx) ||
                            f.name in workTypeFolders())) return@forEach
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

    private fun workTypeFolders(): Set<String> =
        (getSharedPreferences("work_types", MODE_PRIVATE).getString("list", null)
            ?.split("|") ?: listOf("Check Dam", "Crate Wall", "Drain", "Plantation", "Retaining Wall", "Other Work"))
            .map { it.trim() }.toSet()

    /** Looks at the picture and gives a category name (People, Scenery…, or a new one it sees). */
    private fun categoryOf(f: File, type: String): String {
        val bmp: Bitmap? = try {
            if (type == "Photos") loadSmall(f)
            else MediaMetadataRetriever().run {
                setDataSource(f.absolutePath)
                val frame = getFrameAtTime(1_000_000)        // frame at 1 second
                release()
                frame?.let { if (maxOf(it.width, it.height) > 800) Bitmap.createScaledBitmap(it,
                    it.width * 640 / maxOf(it.width, it.height), it.height * 640 / maxOf(it.width, it.height), true) else it }
            }
        } catch (_: Exception) { null }
        if (f.name.contains("screenshot", true) || f.parentFile?.name?.contains("screenshot", true) == true)
            return "Documents & Screenshots"
        if (bmp == null) return "Others"
        val labels = try {
            Tasks.await(labeler.process(InputImage.fromBitmap(bmp, 0))).sortedByDescending { it.confidence }
        } catch (_: Exception) { emptyList() }
        if (labels.isEmpty()) return "Others"

        // add up how strongly each known category is seen
        val score = HashMap<String, Float>()
        labels.forEach { l ->
            categoryWords.forEach { (cat, words) ->
                if (words.any { it.equals(l.text, true) }) score[cat] = (score[cat] ?: 0f) + l.confidence
            }
        }
        score.maxByOrNull { it.value }?.let { return it.key }

        // nothing known: make a new category from what it sees most clearly
        val top = labels.first()
        return if (top.confidence >= 0.7f) top.text.replace(Regex("[/\\\\:*?\"<>|]"), "-") else "Others"
    }

    private fun loadSmall(f: File): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 640) s *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun run(dryRun: Boolean) {
        if (!hasPermission()) { askPermissionIfNeeded(); return }
        val folder = File(pathInput.text.toString().trim())
        if (!folder.isDirectory) { toast("Folder not found: ${folder.path}"); return }
        val includeSub = subfolderCheck.isChecked
        val useCategories = categoryCheck.isChecked
        val dateMode = dateSpinner.selectedItemPosition
        val datePattern = when (dateMode) { 2 -> "yyyy-MM"; 3 -> "yyyy"; else -> "yyyy-MM-dd" }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())

        setBusy(true)
        log(if (dryRun) "PREVIEW (nothing is moved)\n" else "ARRANGING...\n", clear = true)

        Thread {
            val fmt = SimpleDateFormat(datePattern, Locale.US)
            val files = collectFiles(folder, includeSub, folder)
            val counts = sortedMapOf<String, Int>()
            val moves = mutableListOf<Move>()
            var failed = 0

            files.forEachIndexed { i, f ->
                val type = typeOf(f)
                val date = if (dateMode == 0) today else fmt.format(java.util.Date(dateOf(f)))
                val cat = if (useCategories && (type == "Photos" || type == "Videos")) categoryOf(f, type) else null
                val rel = if (cat != null) "$date/$type/$cat" else "$date/$type"
                val destDir = File(folder, rel)
                if (f.parentFile == destDir) return@forEachIndexed             // already in place
                val key = if (cat != null) "$type / $cat" else type
                counts[key] = (counts[key] ?: 0) + 1

                if (dryRun) {
                    log("${f.name}  →  $rel")
                    return@forEachIndexed
                }
                destDir.mkdirs()
                val target = uniqueTarget(File(destDir, f.name))
                val ok = f.renameTo(target) || (try { f.copyTo(target); f.delete(); true } catch (_: Exception) { false })
                if (ok) { moves.add(Move(f, target)); log("✓ ${f.name}  →  $rel") }
                else { failed++; log("✗ Could not move ${f.name}") }
                if (i % 25 == 0 && i > 0) log("   … ${i + 1} of ${files.size}")
            }

            if (!dryRun && moves.isNotEmpty()) {
                File(folder, undoFileName).writeText(
                    moves.joinToString("\n") { "${it.to.absolutePath}\t${it.from.absolutePath}" })
            }

            val summary = buildString {
                append("\n——— Summary ———\n")
                if (counts.isEmpty()) append("Nothing to arrange – no loose files found in this folder.")
                else {
                    counts.forEach { (t, n) -> append("$t: $n\n") }
                    if (dryRun) append("\nTap Arrange to move these files.")
                    else append("\nMoved ${moves.size} files" + if (failed > 0) ", $failed failed." else ".")
                }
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
            folder.listFiles()?.filter { it.isDirectory && it.name.matches(dateFolderRx) }?.forEach { deleteEmptyDirs(it) }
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

    private fun setBusy(busy: Boolean) = buttons.forEach { it.isEnabled = !busy; it.alpha = if (busy) 0.5f else 1f }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
