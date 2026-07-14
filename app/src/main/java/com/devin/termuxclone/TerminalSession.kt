package com.devin.termuxclone

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A persistent interactive shell session, backed by a real `sh` process.
 *
 * Commands are written to the shell's stdin so that state (working directory,
 * environment variables, shell functions) survives between commands, just like a
 * real terminal. A background thread continuously drains stdout/stderr and reports
 * it back through the [Listener].
 *
 * Command completion is detected with a unique sentinel that we echo after every
 * command, which also lets us surface the exit code.
 */
class TerminalSession(
    private val workingDir: File,
    private val homeDir: File,
    private val listener: Listener
) {

    interface Listener {
        /** Raw output produced by the shell (already ANSI-sanitized). */
        fun onOutput(text: String)

        /** A command finished running with the given exit [code]. */
        fun onCommandFinished(code: Int)

        /** The shell process has exited (crashed or was closed). */
        fun onSessionExited(code: Int)
    }

    private var process: Process? = null
    private var writer: Writer? = null
    private var readerThread: Thread? = null
    private val running = AtomicBoolean(false)

    val isRunning: Boolean get() = running.get()

    fun start() {
        if (running.get()) return
        workingDir.mkdirs()
        homeDir.mkdirs()

        val shell = firstExisting("/system/bin/sh", "/bin/sh", "sh")
        val pb = ProcessBuilder(shell)
        pb.directory(workingDir)
        pb.redirectErrorStream(true)
        pb.environment().apply {
            put("HOME", homeDir.absolutePath)
            put("PWD", workingDir.absolutePath)
            put("TMPDIR", workingDir.absolutePath)
            put("TERM", "dumb")
            put("PS1", "")
            val existingPath = get("PATH")
            put("PATH", listOfNotNull(existingPath, "/system/bin", "/system/xbin").joinToString(":"))
        }

        val proc = pb.start()
        process = proc
        writer = OutputStreamWriter(proc.outputStream)
        running.set(true)

        readerThread = Thread { pump(proc) }.apply {
            isDaemon = true
            name = "term-reader"
            start()
        }
    }

    private fun pump(proc: Process) {
        val reader = BufferedReader(InputStreamReader(proc.inputStream))
        val pending = StringBuilder()
        try {
            val buf = CharArray(2048)
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                pending.append(buf, 0, n)
                flushPending(pending)
            }
        } catch (_: Exception) {
            // Stream closed; fall through to exit handling.
        } finally {
            running.set(false)
            val code = try {
                proc.waitFor()
            } catch (_: InterruptedException) {
                -1
            }
            listener.onSessionExited(code)
        }
    }

    /**
     * Emits any complete lines from [pending], intercepting the sentinel line that
     * marks command completion.
     */
    private fun flushPending(pending: StringBuilder) {
        while (true) {
            val nl = pending.indexOf("\n")
            if (nl < 0) break
            val line = pending.substring(0, nl)
            pending.delete(0, nl + 1)

            val marker = line.indexOf(SENTINEL)
            if (marker >= 0) {
                val before = line.substring(0, marker)
                if (before.isNotEmpty()) listener.onOutput(sanitize(before) + "\n")
                val code = line.substring(marker + SENTINEL.length).trim().toIntOrNull() ?: 0
                listener.onCommandFinished(code)
            } else {
                listener.onOutput(sanitize(line) + "\n")
            }
        }
    }

    /** Runs [command] in the shell. Safe to call from the UI thread. */
    fun sendCommand(command: String) {
        val w = writer ?: return
        try {
            w.write(command)
            w.write("\n")
            // Echo the sentinel so we can detect completion and read the exit code.
            w.write("printf '%s%d\\n' '$SENTINEL' \$?\n")
            w.flush()
        } catch (_: Exception) {
            running.set(false)
        }
    }

    /** Writes raw bytes/text to the shell without appending a sentinel. */
    fun writeRaw(text: String) {
        val w = writer ?: return
        try {
            w.write(text)
            w.flush()
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        running.set(false)
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        process?.destroy()
        process = null
        writer = null
    }

    companion object {
        private const val SENTINEL = "__TERMUXCLONE_DONE__"

        /** Strips ANSI escape sequences and normalizes carriage returns. */
        fun sanitize(text: String): String {
            return text
                .replace(ANSI_REGEX, "")
                .replace("\u0007", "")
                .replace("\r", "")
        }

        private val ANSI_REGEX = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B[()][AB0-2]|\u001B[=>]")

        private fun firstExisting(vararg candidates: String): String {
            for (c in candidates) {
                if (c == "sh") return c
                if (File(c).exists()) return c
            }
            return "sh"
        }
    }
}
