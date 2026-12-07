package com.mnm.filearranger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The sorting engine, used by the Arrange button and by the daily auto-sort.
 *
 *   <folder>/Sorted/<Type>[/<Category>]/<Year>/<MM-Month>/file
 *   <folder>/Sorted/Duplicates/file          (exact copies of files already sorted)
 *
 * Files still downloading (.crdownload, .part, changed in the last minute, empty) are skipped.
 */
class Arranger(private val ctx: Context) {

    companion object {
        const val SORTED = "Sorted"
        const val DUPLICATES = "Duplicates"
        const val UNDO_FILE = ".file_arranger_undo.txt"
        private const val INDEX_FILE = ".hash_index.txt"
        val PHOTO_EXT = setOf("jpg", "jpeg", "png", "heic", "heif", "webp", "dng")
        private val PARTIAL_EXT = setOf("crdownload", "part", "partial", "tmp", "temp", "download", "opdownload", "!ut")
        private val OLD_TYPE_FOLDERS = setOf("Photos", "Videos", "Audio", "Documents", "Archives", "Apps", "Others")
        private val DATE_FOLDER = Regex("\\d{4}(-\\d{2}){0,2}")

        fun size(b: Long): String = when {
            b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1L shl 30).toDouble())
            b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1L shl 20).toDouble())
            else -> String.format(Locale.US, "%.0f KB", b / 1024.0)
        }

        fun workTypeFolders(ctx: Context): Set<String> =
            (ctx.getSharedPreferences("work_types", Context.MODE_PRIVATE).getString("list", null)?.split("|")
                ?: listOf("Check Dam", "Crate Wall", "Drain", "Plantation", "Retaining Wall", "Other Work"))
                .map { it.trim() }.toSet()

        fun deleteEmptyDirs(dir: File) {
            if (!dir.isDirectory) return
            dir.listFiles()?.filter { it.isDirectory }?.forEach { deleteEmptyDirs(it) }
            if (dir.listFiles()?.isEmpty() == true) dir.delete()
        }
    }

    data class Result(val counts: Map<String, Int>, val moved: Int, val duplicates: Int, val failed: Int, val skipped: Int)

    // ---------- File types ----------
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
        put("vcf", "Contacts")
    }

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
            "Bee", "Spider", "Larva", "Crocodile", "Turtle"),
        "Food" to setOf("Food", "Cuisine", "Dish", "Fruit", "Bento", "Cake", "Bread", "Cookie", "Pizza",
            "Cheeseburger", "Hot dog", "Pasta", "Tea", "Coffee", "Drink", "Juice", "Wine", "Cappuccino", "Pie",
            "Sushi", "Soup", "Noodle", "Egg", "Dessert", "Candy", "Lunch", "Supper", "Breakfast"),
        "Buildings & Places" to setOf("Building", "Bridge", "Tower", "Skyscraper", "Church", "Castle",
            "Temple", "Monument", "Statue", "Dam", "Pier", "Factory", "House", "Room", "Stadium",
            "Interior design", "Couch", "Bathroom", "Kitchen", "Road", "Street", "City"),
        "Vehicles" to setOf("Car", "Vehicle", "Bus", "Truck", "Tractor", "Motorcycle", "Bicycle", "Train",
            "Airplane", "Boat", "Wheel", "Tire", "Helmet", "Rafting", "Sled", "Racing", "Jet ski", "Skateboard"),
        "Documents & Screenshots" to setOf("Paper", "Poster", "Menu", "Receipt", "Newspaper", "Comics",
            "Text", "Document", "Screenshot", "Handwriting", "Calendar", "Book", "Notebook", "Font"),
        "Phones & Gadgets" to setOf("Mobile phone", "Computer", "Laptop", "Television", "Camera", "Screen",
            "Keyboard", "Monitor", "Headphones", "Gadget", "Cell phone")
    )
    private val labeler by lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.5f).build())
    }

    fun typeOf(f: File): String = typeMap[f.extension.lowercase(Locale.ROOT)] ?: "Others"

    /** Photo's "date taken" if present, else the file's date. */
    fun dateOf(f: File): Long {
        if (f.extension.lowercase(Locale.ROOT) in PHOTO_EXT) {
            try {
                val exif = ExifInterface(f.absolutePath)
                val s = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                if (s != null) SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.let { return it.time }
            } catch (_: Exception) { }
        }
        return f.lastModified()
    }

    /** Half-downloaded or still being written: leave it alone. */
    fun isUnsafe(f: File): Boolean =
        f.extension.lowercase(Locale.ROOT) in PARTIAL_EXT || f.name.startsWith("~") ||
            f.length() == 0L || System.currentTimeMillis() - f.lastModified() < 60_000L

    fun categoryOf(f: File, type: String): String {
        if (f.name.contains("screenshot", true) || f.parentFile?.name?.contains("screenshot", true) == true)
            return "Documents & Screenshots"
        val bmp: Bitmap? = try {
            if (type == "Photos") loadSmall(f) else {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(f.absolutePath)
                    r.getFrameAtTime(1_000_000)?.let { fr ->
                        val m = maxOf(fr.width, fr.height)
                        if (m > 800) Bitmap.createScaledBitmap(fr, fr.width * 640 / m, fr.height * 640 / m, true) else fr
                    }
                } finally { r.release() }
            }
        } catch (_: Exception) { null }
        if (bmp == null) return "Others"
        val labels = try {
            Tasks.await(labeler.process(InputImage.fromBitmap(bmp, 0))).sortedByDescending { it.confidence }
        } catch (_: Exception) { emptyList() }
        if (labels.isEmpty()) return "Others"

        val score = HashMap<String, Float>()
        labels.forEach { l ->
            categoryWords.forEach { (cat, words) ->
                if (words.any { it.equals(l.text, true) }) score[cat] = (score[cat] ?: 0f) + l.confidence
            }
        }
        score.maxByOrNull { it.value }?.let { return it.key }
        val top = labels.first()       // something new: make a category with that name
        return if (top.confidence >= 0.7f) top.text.replace(Regex("[/\\\\:*?\"<>|]"), "-") else "Others"
    }

    private fun loadSmall(f: File): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 640) s *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
    }

    fun collectFiles(dir: File, includeSub: Boolean, top: File = dir): List<File> {
        val out = mutableListOf<File>()
        val skipTop = workTypeFolders(ctx) + OLD_TYPE_FOLDERS + SORTED
        dir.listFiles()?.forEach { f ->
            if (f.name.startsWith(".")) return@forEach
            if (f.isFile) out.add(f)
            else if (includeSub && f.isDirectory) {
                if (dir == top && (f.name in skipTop || f.name.matches(DATE_FOLDER) || f.name.endsWith("_compressed")))
                    return@forEach
                out.addAll(collectFiles(f, true, top))
            }
        }
        return out
    }

    private fun uniqueTarget(t: File): File {
        if (!t.exists()) return t
        val ext = if (t.extension.isEmpty()) "" else ".${t.extension}"
        var i = 1
        while (true) {
            val c = File(t.parentFile, "${t.nameWithoutExtension}_$i$ext")
            if (!c.exists()) return c
            i++
        }
    }

    // ---------- Duplicate finder (same size + same MD5 = same file) ----------
    private class Entry(val path: String, var md5: String?)

    private fun md5(f: File): String? = try {
        val d = MessageDigest.getInstance("MD5")
        f.inputStream().buffered().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = ins.read(buf); if (n < 0) break; d.update(buf, 0, n) }
        }
        d.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { null }

    private fun loadIndex(sorted: File): HashMap<Long, MutableList<Entry>> {
        val idx = HashMap<Long, MutableList<Entry>>()
        val file = File(sorted, INDEX_FILE)
        if (file.exists()) {
            file.readLines().forEach { l ->
                val p = l.split("\t")
                if (p.size == 3) p[0].toLongOrNull()?.let { sz ->
                    idx.getOrPut(sz) { mutableListOf() }.add(Entry(p[2], p[1].takeIf { it != "-" }))
                }
            }
        } else if (sorted.isDirectory) {
            sorted.walkTopDown()
                .onEnter { it.name != DUPLICATES }
                .filter { it.isFile && !it.name.startsWith(".") }
                .forEach { idx.getOrPut(it.length()) { mutableListOf() }.add(Entry(it.absolutePath, null)) }
        }
        return idx
    }

    private fun saveIndex(sorted: File, idx: Map<Long, List<Entry>>) {
        sorted.mkdirs()
        File(sorted, INDEX_FILE).writeText(idx.flatMap { (sz, list) ->
            list.filter { File(it.path).exists() }.map { "$sz\t${it.md5 ?: "-"}\t${it.path}" }
        }.joinToString("\n"))
    }

    private fun isDuplicate(f: File, idx: HashMap<Long, MutableList<Entry>>): Pair<Boolean, String?> {
        val same = idx[f.length()] ?: return false to null
        val mine = md5(f) ?: return false to null
        for (e in same) {
            if (e.path == f.absolutePath) continue
            val other = File(e.path)
            if (!other.exists()) continue
            if (e.md5 == null) e.md5 = md5(other)
            if (e.md5 == mine) return true to mine
        }
        return false to mine
    }

    // ---------- Arrange ----------
    fun arrange(folder: File, includeSub: Boolean, useCategories: Boolean, dryRun: Boolean, log: (String) -> Unit): Result {
        val sorted = File(folder, SORTED)
        val yearFmt = SimpleDateFormat("yyyy", Locale.US)
        val monthFmt = SimpleDateFormat("MM-MMMM", Locale.ENGLISH)
        val files = collectFiles(folder, includeSub)
        val idx = loadIndex(sorted)
        val counts = sortedMapOf<String, Int>()
        val undo = StringBuilder()
        var moved = 0; var dups = 0; var failed = 0; var skipped = 0

        files.forEachIndexed { i, f ->
            if (isUnsafe(f)) { skipped++; log("⏳ ${f.name} – still downloading / empty, skipped"); return@forEachIndexed }
            val (dup, hash) = isDuplicate(f, idx)
            val type = typeOf(f)
            val rel: String
            if (dup) {
                rel = "$SORTED/$DUPLICATES"
                dups++
            } else {
                val d = Date(dateOf(f))
                val cat = if (useCategories && (type == "Photos" || type == "Videos")) categoryOf(f, type) else null
                val ym = "${yearFmt.format(d)}/${monthFmt.format(d)}"
                rel = if (cat != null) "$SORTED/$type/$cat/$ym" else "$SORTED/$type/$ym"
            }
            val key = if (dup) "Duplicates" else rel.removePrefix("$SORTED/").substringBeforeLast("/").substringBeforeLast("/")
            counts[key] = (counts[key] ?: 0) + 1

            if (dryRun) {
                log("${f.name}  →  $rel")
                if (!dup) idx.getOrPut(f.length()) { mutableListOf() }.add(Entry(f.absolutePath, hash))
                return@forEachIndexed
            }
            val destDir = File(folder, rel).apply { mkdirs() }
            val target = uniqueTarget(File(destDir, f.name))
            val ok = f.renameTo(target) || (try { f.copyTo(target); f.delete(); true } catch (_: Exception) { false })
            if (ok) {
                moved++
                undo.append("${target.absolutePath}\t${f.absolutePath}\n")
                if (!dup) idx.getOrPut(target.length()) { mutableListOf() }.add(Entry(target.absolutePath, hash))
                log((if (dup) "♊ " else "✓ ") + "${f.name}  →  $rel")
            } else { failed++; log("✗ Could not move ${f.name}") }
            if (i > 0 && i % 25 == 0) log("   … ${i + 1} of ${files.size}")
        }
        if (!dryRun) {
            if (moved > 0) File(folder, UNDO_FILE).writeText(undo.toString())
            if (sorted.exists() || moved > 0) saveIndex(sorted, idx)
        }
        return Result(counts, moved, dups, failed, skipped)
    }

    /** Puts the files of the last arrange back. Returns how many were moved back. */
    fun undo(folder: File): Int {
        val undoFile = File(folder, UNDO_FILE)
        if (!undoFile.exists()) return -1
        var back = 0
        undoFile.readLines().forEach { line ->
            val p = line.split("\t")
            if (p.size != 2) return@forEach
            val now = File(p[0]); val orig = File(p[1])
            if (now.exists()) {
                orig.parentFile?.mkdirs()
                if (now.renameTo(uniqueTarget(orig))) back++
            }
        }
        undoFile.delete()
        deleteEmptyDirs(File(folder, SORTED))
        return back
    }
}
