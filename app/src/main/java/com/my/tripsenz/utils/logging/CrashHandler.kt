package com.my.tripsenz.utils.logging

import android.content.Context

class CrashHandler(private val context: Context) : Thread.UncaughtExceptionHandler {
    private val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        AppLogger.log(context, "🔥 CRASH: ${throwable.message}\n${throwable.stackTraceToString()}")
        defaultHandler?.uncaughtException(thread, throwable)   // Let Android crash normally
    }
}
