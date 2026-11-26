package io.github.gcbond.openhc.settings

import java.io.File

/** Use a separate file so a dying thread never waits on the diagnostic log lock. */
internal object CrashEvidence {
    fun install(directory: File, recovered: (String) -> Unit) {
        val file = File(directory, "last-java-crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        runCatching {
            if (file.isFile) {
                recovered(file.readText())
                file.delete()
            }
        }
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file.outputStream().use { out ->
                    out.write(report(thread, error).toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
            } catch (_: Throwable) {
                // Even low memory or a full disk must not replace the normal Android crash handler.
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
    }

    internal fun report(thread: Thread, error: Throwable): String = buildString {
        appendLine("未捕获异常 timeMs=${System.currentTimeMillis()} thread=${thread.name.take(80)}")
        var cause: Throwable? = error
        repeat(5) {
            val current = cause ?: return@buildString
            appendLine(current.javaClass.name)
            current.stackTrace.take(32).forEach { frame -> appendLine("  at $frame") }
            cause = current.cause
        }
    }
}
