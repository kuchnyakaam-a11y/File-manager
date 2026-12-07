package com.mnm.filearranger

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Daily automatic sorting: settings, scheduling and the background job. */
object AutoSort {
    private const val PREFS = "auto_sort"
    private const val WORK = "daily_sort"
    private const val CHANNEL = "auto_sort"

    val FOLDER_CHOICES = listOf(
        "Download" to "Download",
        "Camera" to "DCIM/Camera",
        "Screenshots" to "Pictures/Screenshots",
        "WhatsApp Images" to "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
        "WhatsApp Documents" to "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"
    )

    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(c: Context) = p(c).getBoolean("on", false)
    fun setOn(c: Context, on: Boolean) = p(c).edit().putBoolean("on", on).apply()
    fun hour(c: Context) = p(c).getInt("hour", 22)
    fun minute(c: Context) = p(c).getInt("minute", 0)
    fun setTime(c: Context, h: Int, m: Int) = p(c).edit().putInt("hour", h).putInt("minute", m).apply()
    fun timeText(c: Context): String {
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour(c)); set(Calendar.MINUTE, minute(c)) }
        return SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(cal.time)
    }
    fun folders(c: Context): Set<String> = p(c).getStringSet("folders", null) ?: setOf("Download")
    fun setFolder(c: Context, rel: String, on: Boolean) {
        val s = folders(c).toMutableSet()
        if (on) s.add(rel) else s.remove(rel)
        p(c).edit().putStringSet("folders", s).apply()
    }
    fun lastRunText(c: Context): String = p(c).getString("last", null) ?: "Not run yet."

    fun schedule(c: Context) {
        val now = Calendar.getInstance()
        val next = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour(c)); set(Calendar.MINUTE, minute(c)); set(Calendar.SECOND, 0)
            if (before(now)) add(Calendar.DAY_OF_MONTH, 1)
        }
        val req = PeriodicWorkRequestBuilder<SortWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(next.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, req)
    }

    fun cancel(c: Context) = WorkManager.getInstance(c).cancelUniqueWork(WORK)

    fun runNow(c: Context) {
        WorkManager.getInstance(c).enqueue(OneTimeWorkRequestBuilder<SortWorker>().build())
    }

    /** Sorts every chosen folder; returns a short summary. */
    fun sortAll(c: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager())
            return "Could not sort – \"All files access\" is off."
        val arranger = Arranger(c)
        val root = Environment.getExternalStorageDirectory()
        var moved = 0; var dups = 0
        val parts = mutableListOf<String>()
        folders(c).forEach { rel ->
            val f = File(root, rel)
            if (!f.isDirectory) return@forEach
            val r = arranger.arrange(f, includeSub = false, useCategories = true, dryRun = false) { }
            moved += r.moved; dups += r.duplicates
            if (r.moved > 0) parts.add("${f.name}: ${r.moved}")
        }
        val time = SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH).format(Date())
        val text = if (moved == 0) "Last auto-sort: $time – nothing new."
        else "Last auto-sort: $time – $moved files sorted" + (if (dups > 0) " ($dups duplicates)" else "") +
                "\n" + parts.joinToString(", ")
        p(c).edit().putString("last", text).apply()
        if (moved > 0) notify(c, "Sorted $moved files", parts.joinToString(", ") +
                if (dups > 0) " • $dups duplicates" else "")
        return text
    }

    private fun notify(c: Context, title: String, body: String) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Daily sorting", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CHANNEL)
        else @Suppress("DEPRECATION") android.app.Notification.Builder(c)
        val n = b.setSmallIcon(R.drawable.ic_folder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(android.app.Notification.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { nm.notify(7, n) } catch (_: SecurityException) { }
    }
}

class SortWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        return try {
            AutoSort.sortAll(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
