package com.quizo.ai.core.llm

interface LlmLogger {
    val isVerboseEnabled: Boolean get() = false
    fun v(tag: String, message: String) {}
    fun d(tag: String, message: String) {}
    fun i(tag: String, message: String) {}
    fun e(tag: String, message: String, throwable: Throwable? = null) {}
}

object NoopLlmLogger : LlmLogger
