package dev.fqinglars.hugin.tools

import java.util.concurrent.TimeUnit

object ShellCommandRunner {
    data class Result(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean,
    )

    fun run(
        command: String,
        timeoutSeconds: Int,
        shellPath: String = "/system/bin/sh",
        maxOutputChars: Int = 8_000,
    ): Result {
        val process = ProcessBuilder(shellPath, "-c", command)
            .redirectErrorStream(true)
            .start()
        val output = StringBuilder()
        val lock = Any()
        var truncated = false
        val reader = Thread({
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        synchronized(lock) {
                            if (output.length + line.length + 1 <= maxOutputChars) {
                                output.append(line).append('\n')
                            } else {
                                val remaining = maxOutputChars - output.length
                                if (remaining > 0) output.append(line.take(remaining))
                                truncated = true
                            }
                        }
                    }
                }
            }
        }, "hugin-shell-reader").apply {
            isDaemon = true
            start()
        }
        val safeTimeout = timeoutSeconds.coerceIn(1, 15)
        val finished = process.waitFor(safeTimeout.toLong(), TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            runCatching { process.waitFor(500, TimeUnit.MILLISECONDS) }
        }
        runCatching { reader.join(500) }
        val exit = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1
        val text = synchronized(lock) {
            buildString {
                append(output.toString().trimEnd())
                if (truncated) {
                    if (isNotEmpty()) append('\n')
                    append("… (вывод обрезан)")
                }
            }
        }
        return Result(exitCode = exit, output = text, timedOut = !finished)
    }
}
