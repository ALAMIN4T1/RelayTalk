package com.example.core

import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CrashGuard private constructor(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    fun install() {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                saveCrash(thread.name, throwable)
            } catch (_: Exception) {
                // Avoid crashing inside crash handler
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun saveCrash(threadName: String, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val report = buildString {
            appendLine("RelayTalk Crash Report")
            appendLine("Time: $timestamp")
            appendLine("Thread: $threadName")
            appendLine("Message: ${throwable.message ?: throwable.javaClass.simpleName}")
            appendLine("---")
            append(sw.toString().take(4000))
        }
        prefs.edit().putString(KEY_LAST_CRASH, report).commit()
    }

    fun getLastCrash(): String? = prefs.getString(KEY_LAST_CRASH, null)

    fun clearLastCrash() {
        prefs.edit().remove(KEY_LAST_CRASH).apply()
    }

    companion object {
        private const val PREFS_NAME = "relaytalk_crash_guard"
        private const val KEY_LAST_CRASH = "last_crash_report"

        @Volatile
        private var instance: CrashGuard? = null

        fun get(context: Context): CrashGuard {
            return instance ?: synchronized(this) {
                instance ?: CrashGuard(context.applicationContext).also { instance = it }
            }
        }
    }
}
