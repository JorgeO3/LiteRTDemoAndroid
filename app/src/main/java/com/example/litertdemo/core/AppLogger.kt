package com.example.litertdemo.core

import android.app.Application
import android.content.pm.ApplicationInfo
import android.util.Log

object AppLogger {

    private const val MAX_TAG_LENGTH = 23

    @Volatile private var enabled: Boolean = true
    @Volatile private var minLevel: Int = Log.VERBOSE
    @Volatile private var tagPrefix: String = ""
    @Volatile private var honorSystemProperties: Boolean = false

    @Synchronized
    fun init(
        application: Application? = null,
        isDebug: Boolean? = null,
        enabled: Boolean? = null,
        minLevel: Int? = null,
        prefix: String? = null,
        honorSystemProperties: Boolean? = null
    ) {
        val isDebuggable = isDebug ?: application?.let {
            (it.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        } ?: false

        this.enabled = enabled ?: true
        this.minLevel = minLevel ?: if (isDebuggable) Log.DEBUG else Log.ERROR
        this.tagPrefix = prefix ?: ""
        this.honorSystemProperties = honorSystemProperties ?: false

        if (this.enabled && this.minLevel <= Log.INFO) {
            Log.i(formatTag("Init"), buildConfigMessage())
        }
    }

    @Synchronized
    fun configure(
        enabled: Boolean? = null,
        minLevel: Int? = null,
        prefix: String? = null,
        honorSystemProperties: Boolean? = null
    ) {
        enabled?.let { this.enabled = it }
        minLevel?.let { this.minLevel = it }
        prefix?.let { this.tagPrefix = it }
        honorSystemProperties?.let { this.honorSystemProperties = it }

        if (this.enabled && this.minLevel <= Log.INFO) {
            Log.i(formatTag("Config"), buildConfigMessage())
        }
    }

    fun disable() {
        configure(enabled = false, minLevel = Log.ASSERT)
    }

    fun enable() {
        configure(enabled = true, minLevel = Log.DEBUG)
    }

    fun isLoggable(level: Int, tag: String): Boolean {
        if (!enabled || minLevel > level) return false
        return if (honorSystemProperties) Log.isLoggable(tag, level) else true
    }

    fun formatTag(component: String): String {
        val fullTag = if (tagPrefix.isEmpty()) component else "$tagPrefix-$component"
        return if (fullTag.length <= MAX_TAG_LENGTH) fullTag else fullTag.take(MAX_TAG_LENGTH)
    }

    private fun buildConfigMessage(): String =
        "enabled=$enabled, minLevel=$minLevel, prefix=$tagPrefix, honorSystemProperties=$honorSystemProperties"
}

fun shouldLog(level: Int, tag: String): Boolean = AppLogger.isLoggable(level, tag)

// Logging functions with lazy evaluation
inline fun logV(tag: String, message: () -> String) {
    if (shouldLog(Log.VERBOSE, tag)) Log.v(tag, message())
}

inline fun logD(tag: String, message: () -> String) {
    if (shouldLog(Log.DEBUG, tag)) Log.d(tag, message())
}

inline fun logI(tag: String, message: () -> String) {
    if (shouldLog(Log.INFO, tag)) Log.i(tag, message())
}

inline fun logW(tag: String, message: () -> String) {
    if (shouldLog(Log.WARN, tag)) Log.w(tag, message())
}

inline fun logW(tag: String, throwable: Throwable, message: () -> String) {
    if (shouldLog(Log.WARN, tag)) Log.w(tag, message(), throwable)
}

inline fun logE(tag: String, message: () -> String) {
    if (shouldLog(Log.ERROR, tag)) Log.e(tag, message())
}

inline fun logE(tag: String, throwable: Throwable, message: () -> String) {
    if (shouldLog(Log.ERROR, tag)) Log.e(tag, message(), throwable)
}

// Extension functions with auto-generated tags
inline fun <reified T> T.logD(noinline message: () -> String) {
    logD(AppLogger.formatTag(T::class.java.simpleName), message)
}

inline fun <reified T> T.logI(noinline message: () -> String) {
    logI(AppLogger.formatTag(T::class.java.simpleName), message)
}

inline fun <reified T> T.logE(noinline message: () -> String) {
    logE(AppLogger.formatTag(T::class.java.simpleName), message)
}

inline fun <reified T> T.logE(throwable: Throwable, noinline message: () -> String) {
    logE(AppLogger.formatTag(T::class.java.simpleName), throwable, message)
}