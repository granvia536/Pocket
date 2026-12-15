package com.granvia.pocket

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PocketApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DebugLog.install(this)
    }
}

object DebugLog {
    private const val FILE_NAME = "Pocket-debug-log.txt"
    @Volatile private var installed = false

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        installed = true
        record(context, "========== APP PROCESS START ==========")
        record(context, "Device: ${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        record(context, "App package: ${context.packageName}")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(context, "UNCAUGHT CRASH on thread '${thread.name}'", error)
            try {
                previous?.uncaughtException(thread, error)
            } catch (_: Throwable) {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    fun file(context: Context): File {
        val directory = context.getExternalFilesDir("logs") ?: File(context.filesDir, "logs")
        if (!directory.exists()) directory.mkdirs()
        return File(directory, FILE_NAME)
    }

    @Synchronized
    fun record(context: Context, message: String, error: Throwable? = null) {
        runCatching {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
            val output = file(context)
            output.parentFile?.mkdirs()
            output.appendText("[$stamp] $message\n")
            if (error != null) {
                val writer = StringWriter()
                error.printStackTrace(PrintWriter(writer))
                output.appendText(writer.toString() + "\n")
            }
            if (output.length() > 2L * 1024L * 1024L) {
                output.writeText(output.readLines().takeLast(12000).joinToString("\n") + "\n")
            }
            copyToDownloads(context, output)
        }
    }

    // Android 10+ allows an app to create its own file in Downloads without storage permission.
    // This makes startup crash logs visible in the normal Downloads folder, even if Pocket
    // cannot be opened and Android hides Android/data from the file manager.
    private fun copyToDownloads(context: Context, source: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.applicationContext.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = android.os.Environment.DIRECTORY_DOWNLOADS + "/"
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
            MediaStore.MediaColumns.RELATIVE_PATH + "=?"
        val existing = resolver.query(
            collection, projection, selection, arrayOf(FILE_NAME, relativePath), null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                android.content.ContentUris.withAppendedId(collection, cursor.getLong(0))
            } else null
        }

        val uri = existing ?: resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        }) ?: return

        resolver.openOutputStream(uri, "wt")?.use { destination ->
            source.inputStream().use { input -> input.copyTo(destination) }
        }
    }
}
