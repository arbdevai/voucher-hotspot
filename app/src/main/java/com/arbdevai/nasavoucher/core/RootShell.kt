package com.arbdevai.nasavoucher.core

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

object RootShell {
    data class Result(val exitCode: Int, val output: String) {
        val ok: Boolean get() = exitCode == 0
    }

    fun exec(command: String, timeoutSec: Long = 20): Result {
        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val out = StringBuilder()
            val readerThread = Thread {
                try {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line = reader.readLine()
                        while (line != null) {
                            synchronized(out) { out.append(line).append('\n') }
                            line = reader.readLine()
                        }
                    }
                } catch (_: Exception) {
                }
            }
            readerThread.isDaemon = true
            readerThread.start()
            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(1000)
                Result(-1, synchronized(out) { out.toString() } + "\n[timeout]")
            } else {
                readerThread.join(2000)
                Result(process.exitValue(), synchronized(out) { out.toString() })
            }
        } catch (e: Exception) {
            Result(-1, e.message ?: "gagal menjalankan su")
        }
    }

    fun checkRoot(): Boolean {
        val r = exec("id -u", timeoutSec = 15)
        return r.ok && r.output.trim().lines().lastOrNull()?.trim() == "0"
    }
}
