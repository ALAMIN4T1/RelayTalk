package com.example.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class LogCategory(val label: String) {
    SYSTEM("SYS"),
    MESH("MESH"),
    INTERNET("NET"),
    RELAY("RELAY"),
    AUDIO("AUDIO"),
    ERROR("ERR")
}

data class LogEntry(
    val id: Long,
    val timestampMs: Long,
    val timeLabel: String,
    val category: LogCategory,
    val message: String
)

class EventLogger {
    private val nextId = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun log(category: LogCategory, message: String) {
        val now = System.currentTimeMillis()
        val timeLabel = synchronized(timeFormat) { timeFormat.format(Date(now)) }
        val entry = LogEntry(
            id = nextId.getAndIncrement(),
            timestampMs = now,
            timeLabel = timeLabel,
            category = category,
            message = message
        )
        _entries.update { current ->
            (listOf(entry) + current).take(MAX_ENTRIES)
        }
    }

    fun clear() {
        _entries.value = emptyList()
    }

    fun exportText(): String {
        return _entries.value
            .asReversed()
            .joinToString("\n") { "[${it.timeLabel}] [${it.category.label}] ${it.message}" }
    }

    companion object {
        private const val MAX_ENTRIES = 200
    }
}
