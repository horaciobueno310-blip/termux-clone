package com.devin.termuxclone

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.devin.termuxclone.databinding.ActivityMainBinding
import java.io.File

class MainActivity : AppCompatActivity(), TerminalSession.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var session: TerminalSession

    private val history = ArrayList<String>()
    private var historyIndex = -1
    private var commandRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        buildExtraKeys()
        setupInput()
        printBanner()
        startSession()
    }

    // region Session lifecycle

    private fun startSession() {
        val work = File(filesDir, "home")
        session = TerminalSession(workingDir = work, homeDir = work, listener = this)
        session.start()
    }

    private fun restartSession() {
        if (this::session.isInitialized) session.destroy()
        commandRunning = false
        appendSystem("\n[session restarted]\n")
        startSession()
    }

    override fun onDestroy() {
        if (this::session.isInitialized) session.destroy()
        super.onDestroy()
    }

    // endregion

    // region UI setup

    private fun setupInput() {
        binding.runButton.setOnClickListener { submitCommand() }
        binding.inputField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCommand()
                true
            } else {
                false
            }
        }
    }

    private fun submitCommand() {
        val raw = binding.inputField.text.toString()
        if (raw.isBlank()) return
        val command = raw.trimEnd('\n')

        history.add(command)
        historyIndex = history.size
        binding.inputField.setText("")

        appendPrompt(command)

        when (command.trim()) {
            "clear", "cls" -> {
                binding.outputText.text = ""
                return
            }
            "exit" -> {
                restartSession()
                return
            }
        }

        commandRunning = true
        session.sendCommand(command)
    }

    private fun buildExtraKeys() {
        val keys = listOf(
            "ESC" to KeyAction.Esc,
            "TAB" to KeyAction.Insert("\t"),
            "▲" to KeyAction.HistoryPrev,
            "▼" to KeyAction.HistoryNext,
            "^C" to KeyAction.CtrlC,
            "-" to KeyAction.Insert("-"),
            "/" to KeyAction.Insert("/"),
            "|" to KeyAction.Insert("|"),
            "~" to KeyAction.Insert("~"),
            "$" to KeyAction.Insert("$"),
            "*" to KeyAction.Insert("*"),
            "\"" to KeyAction.Insert("\""),
        )
        for ((label, action) in keys) {
            binding.extraKeys.addView(makeKey(label, action))
        }
    }

    private fun makeKey(label: String, action: KeyAction): Button {
        val btn = Button(this)
        btn.text = label
        btn.isAllCaps = false
        btn.setTextColor(Color.WHITE)
        btn.setBackgroundResource(R.drawable.key_background)
        btn.setPadding(dp(14), dp(4), dp(14), dp(4))
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        btn.minWidth = dp(44)
        btn.minimumWidth = dp(44)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginEnd = dp(4)
        btn.layoutParams = lp
        btn.setOnClickListener { onKeyAction(action) }
        return btn
    }

    private fun onKeyAction(action: KeyAction) {
        val field = binding.inputField
        when (action) {
            is KeyAction.Insert -> {
                val start = field.selectionStart.coerceAtLeast(0)
                field.text.insert(start, action.text)
            }
            KeyAction.Esc -> field.setText("")
            KeyAction.CtrlC -> {
                appendSystem("^C\n")
                field.setText("")
                if (commandRunning) restartSession()
            }
            KeyAction.HistoryPrev -> navigateHistory(-1)
            KeyAction.HistoryNext -> navigateHistory(1)
        }
    }

    private fun navigateHistory(direction: Int) {
        if (history.isEmpty()) return
        historyIndex = (historyIndex + direction).coerceIn(0, history.size)
        if (historyIndex >= history.size) {
            binding.inputField.setText("")
        } else {
            binding.inputField.setText(history[historyIndex])
            binding.inputField.setSelection(binding.inputField.text.length)
        }
    }

    // endregion

    // region Output rendering

    private fun printBanner() {
        val banner = buildString {
            append("TermuxClone  v1.0\n")
            append("A Termux-like terminal emulator\n")
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL}\n")
            append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("Type a command below and press RUN.\n")
            append("Try: ls, pwd, echo hi, uname -a, whoami\n")
            append("----------------------------------------\n")
        }
        appendColored(banner, ContextColorAccent())
    }

    private fun ContextColorAccent() = getColor(R.color.term_accent)

    private fun appendPrompt(command: String) {
        val prompt = SpannableString("$ $command\n")
        prompt.setSpan(
            ForegroundColorSpan(getColor(R.color.term_prompt)),
            0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        binding.outputText.append(prompt)
        scrollToBottom()
    }

    private fun appendSystem(text: String) {
        appendColored(text, getColor(R.color.term_accent))
    }

    private fun appendColored(text: String, color: Int) {
        val span = SpannableString(text)
        span.setSpan(
            ForegroundColorSpan(color), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        binding.outputText.append(span)
        scrollToBottom()
    }

    private fun scrollToBottom() {
        binding.outputScroll.post {
            binding.outputScroll.fullScroll(android.view.View.FOCUS_DOWN)
        }
    }

    // endregion

    // region TerminalSession.Listener

    override fun onOutput(text: String) {
        runOnUiThread {
            binding.outputText.append(text)
            scrollToBottom()
        }
    }

    override fun onCommandFinished(code: Int) {
        runOnUiThread {
            commandRunning = false
            if (code != 0) {
                appendColored("[exit $code]\n", getColor(R.color.term_error))
            }
        }
    }

    override fun onSessionExited(code: Int) {
        runOnUiThread {
            commandRunning = false
            appendColored("\n[session exited: $code]\n", getColor(R.color.term_error))
        }
    }

    // endregion

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_clear -> {
                binding.outputText.text = ""
                true
            }
            R.id.action_restart -> {
                restartSession()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private sealed class KeyAction {
        data class Insert(val text: String) : KeyAction()
        object Esc : KeyAction()
        object CtrlC : KeyAction()
        object HistoryPrev : KeyAction()
        object HistoryNext : KeyAction()
    }
}
