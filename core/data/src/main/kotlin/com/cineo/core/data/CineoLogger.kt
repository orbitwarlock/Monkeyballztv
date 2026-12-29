package com.cineo.core.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Lightweight crash-safe ring-buffer diagnostic logger.
 * Strips passwords/tokens/API keys before storing so logs are safe to view or share.
 */
object CineoLogger {
    private const val MAX_ENTRIES = 250
    private val buffer = ConcurrentLinkedDeque<String>()
    private val dateFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        if (logFile == null) {
            logFile = File(context.cacheDir, "monkeyballz_diag.log")
        }
    }

    fun log(tag: String, message: String) {
        val clean = redactSecrets(message)
        val ts = synchronized(dateFmt) { dateFmt.format(Date()) }
        val line = "[$ts][$tag] $clean"
        buffer.addLast(line)
        while (buffer.size > MAX_ENTRIES) buffer.pollFirst()
        runCatching {
            logFile?.let { file ->
                if (file.length() > 128_000L) file.writeText(dumpText() + "\n")
                else file.appendText(line + "\n")
            }
        }
    }

    fun entries(): List<String> = buffer.toList()

    fun dumpText(): String = buffer.joinToString("\n")

    fun clear() {
        buffer.clear()
        runCatching { logFile?.delete() }
    }

    private fun redactSecrets(input: String): String = input
        .replace(Regex("(password|api_key|token|secret)=([^&\\s]+)", RegexOption.IGNORE_CASE), "$1=***")
        .replace(Regex("Bearer\\s+[A-Za-z0-9._\\-]+", RegexOption.IGNORE_CASE), "Bearer ***")
}
