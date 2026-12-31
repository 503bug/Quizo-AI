package com.quizo.ai.core.debug

import android.util.Log
import com.quizo.ai.BuildConfig
import com.quizo.ai.core.common.formatDebugTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppDebugLogEntry(
    val timestamp: Long,
    val level: String,
    val tag: String,
    val message: String
)

object AppDebugLogStore {
    private const val maxEntries = 400
    val enabled: Boolean = BuildConfig.SHOW_DEBUG_LOGS
    val verboseLlmEnabled: Boolean = BuildConfig.SHOW_DEBUG_LOGS && BuildConfig.VERBOSE_LLM_LOGS
    private val _entries = MutableStateFlow<List<AppDebugLogEntry>>(emptyList())
    val entries: StateFlow<List<AppDebugLogEntry>> = _entries.asStateFlow()

    fun v(tag: String, message: String) {
        if (!verboseLlmEnabled) return
        Log.d(tag, message)
        append("V", tag, message)
    }

    fun d(tag: String, message: String) {
        if (!enabled) return
        Log.d(tag, message)
        append("D", tag, message)
    }

    fun i(tag: String, message: String) {
        if (!enabled) return
        Log.i(tag, message)
        append("I", tag, message)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (!enabled) return
        Log.e(tag, message, throwable)
        append(
            level = "E",
            tag = tag,
            message = buildString {
                append(message)
                throwable?.let {
                    append('\n')
                    append(Log.getStackTraceString(it))
                }
            }
        )
    }

    fun clear() {
        if (!enabled) return
        _entries.value = emptyList()
    }

    fun exportText(): String {
        if (!enabled) return ""
        return _entries.value.joinToString("\n\n") { entry ->
            "${formatDebugTime(entry.timestamp)} ${entry.level}/${entry.tag}\n${entry.message}\n"
        }
    }

    private fun append(level: String, tag: String, message: String) {
        val entry = AppDebugLogEntry(
            timestamp = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        _entries.value = (_entries.value + entry).takeLast(maxEntries)
    }
}