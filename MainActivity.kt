package com.heplus.studio

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Typeface
import android.text.Editable
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.*
import android.text.InputType
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.util.concurrent.Executors
import java.util.regex.Pattern

// ============================================================
// SMART EDITOR
// ============================================================

class SmartEditText(context: android.content.Context) : EditText(context) {

    private val indentSize = 4

    private val pairs = mapOf(
        '(' to ')',
        '[' to ']',
        '{' to '}',
        '"' to '"',
        '\'' to '\''
    )

    private fun insertAtCursor(value: String) {
        val start = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)

        text.replace(start, end, value)
        setSelection(start + value.length)
    }

    private fun handleCharacter(char: Char): Boolean {
        val cursor = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)

        if (cursor != end) return false

        if (char in ")}]\"'" &&
            cursor < text.length &&
            text[cursor] == char
        ) {
            setSelection(cursor + 1)
            return true
        }

        val closing = pairs[char]

        if (closing != null) {
            text.insert(cursor, "$char$closing")
            setSelection(cursor + 1)
            return true
        }

        if (char in ")}]") {
            val lineStart =
                text.toString().lastIndexOf('\n', cursor - 1) + 1

            val before = text.substring(lineStart, cursor)

            if (before.all { it == ' ' || it == '\t' } &&
                before.length >= indentSize
            ) {
                val reduced = before.dropLast(indentSize)

                text.replace(lineStart, cursor, reduced + char)
                setSelection(lineStart + reduced.length + 1)
                return true
            }
        }

        return false
    }

    private fun handleNewline(): Boolean {
        val cursor = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)

        val lineStart =
            text.toString().lastIndexOf('\n', cursor - 1) + 1

        val before = text.substring(lineStart, cursor)
        val after = text.substring(end)

        val indent = before.takeWhile {
            it == ' ' || it == '\t'
        }

        val trimmed = before.trimEnd()
        val nextChar = after.firstOrNull()

        if (nextChar == '}' && trimmed.endsWith("{")) {
            val innerIndent = indent + " ".repeat(indentSize)
            val insertion = "\n$innerIndent\n$indent"

            text.replace(cursor, end, insertion)
            setSelection(cursor + 1 + innerIndent.length)
            return true
        }

        if (before.all { it == ' ' || it == '\t' } &&
            nextChar in listOf('}', ')', ']')
        ) {
            val reducedIndent =
                if (indent.length >= indentSize)
                    indent.dropLast(indentSize)
                else indent

            insertAtCursor("\n$reducedIndent")
            return true
        }

        val extraIndent =
            if (trimmed.endsWith("{") || trimmed.endsWith(":"))
                " ".repeat(indentSize)
            else ""

        insertAtCursor("\n$indent$extraIndent")
        return true
    }

    private fun handleBackspace(): Boolean {
        val cursor = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)

        if (cursor != end || cursor <= 0) return false

        if (cursor < text.length &&
            pairs[text[cursor - 1]] == text[cursor]
        ) {
            text.delete(cursor - 1, cursor + 1)
            setSelection(cursor - 1)
            return true
        }

        val lineStart =
            text.toString().lastIndexOf('\n', cursor - 1) + 1

        val before = text.substring(lineStart, cursor)

        if (before.isNotEmpty() &&
            before.all { it == ' ' } &&
            before.length % indentSize == 0
        ) {
            text.delete(cursor - indentSize, cursor)
            setSelection(cursor - indentSize)
            return true
        }

        return false
    }

    override fun onCreateInputConnection(
        outAttrs: EditorInfo
    ): InputConnection? {
        val connection =
            super.onCreateInputConnection(outAttrs) ?: return null

        return object : InputConnectionWrapper(connection, true) {

            override fun commitText(
                textValue: CharSequence?,
                newCursorPosition: Int
            ): Boolean {
                val value = textValue?.toString() ?: ""

                if (value == "\n" || value == "\r\n") {
                    return handleNewline()
                }

                if (value == "\t") {
                    insertAtCursor(" ".repeat(indentSize))
                    return true
                }

                if (value.length == 1 && handleCharacter(value[0])) {
                    return true
                }

                return super.commitText(textValue, newCursorPosition)
            }

            override fun deleteSurroundingText(
                beforeLength: Int,
                afterLength: Int
            ): Boolean {
                if (beforeLength == 1 &&
                    afterLength == 0 &&
                    handleBackspace()
                ) {
                    return true
                }

                return super.deleteSurroundingText(
                    beforeLength,
                    afterLength
                )
            }
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent
    ): Boolean {
        if (keyCode == KeyEvent.KEYCODE_TAB) {
            insertAtCursor(" ".repeat(indentSize))
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_ENTER) {
            return handleNewline()
        }

        if (keyCode == KeyEvent.KEYCODE_DEL && handleBackspace()) {
            return true
        }

        return super.onKeyDown(keyCode, event)
    }
}

// ============================================================
// MAIN ACTIVITY
// ============================================================

class MainActivity : Activity() {

    private lateinit var editor: EditText
    private lateinit var output: TextView
    private lateinit var fileLabel: TextView
    private lateinit var statusLabel: TextView

    private var currentName = "main.hep"
    private val worker = Executors.newSingleThreadExecutor()
    private var projectName = "default"

    private val projectDir: File
        get() = File(filesDir, "projects/$projectName").apply {
            mkdirs()
        }

    private var highlighting = false

    private val examples = linkedMapOf(
        "Hello world" to "show(\"Hello from He+ Studio!\")!\n",
        "Variables and math" to
            ":: language = \"He+\"!\n:= a = 12!\n:= b = 8!\nshow(language ++ \" result: \" ++ (a + b))!\n",
        "Loop" to
            "foreach n -> [1, 2, 3, 4, 5] {\n    show(n)!\n}\n",
        "Function" to
            "fn greet(name) {\n    show(\"Hello, \" ++ name ++ \"!\")!\n}\n\ngreet(\"He+ developer\")!\n",
        "Condition" to
            ":: score = 85!\n? score >= 50 {\n    show(\"Passed!\")!\n}\n: {\n    show(\"Try again!\")!\n}\n"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = 0xFF0B1020.toInt()
        window.navigationBarColor = 0xFF0B1020.toInt()
        window.decorView.systemUiVisibility = 0

        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }

        val prefs = getSharedPreferences("heplus", MODE_PRIVATE)

        projectName =
            prefs.getString("project", "default") ?: "default"

        currentName =
            prefs.getString("file", "main.hep")
                ?.takeIf {
                    it.matches(
                        Regex(
                            "[A-Za-z0-9_.-]+\\.hep",
                            RegexOption.IGNORE_CASE
                        )
                    )
                } ?: "main.hep"

        buildInterface()

        val starter = File(projectDir, currentName)

        if (!starter.exists()) {
            starter.writeText(examples["Hello world"]!!)
        }

        editor.setText(starter.readText())
        intent?.data?.let { importUri(it) }
    }

        // ========================================================
    // INTERFACE
    // ========================================================

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B1020.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val header = TextView(this).apply {
            text = "He+ Studio"
            textSize = 23f
            setTextColor(0xFFE5EDFA.toInt())
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(header)

        fileLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF91A4C4.toInt())
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(fileLabel)

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        toolbar.addView(
            actionButton("Run") { runProgram() },
            buttonWeight()
        )
        toolbar.addView(
            actionButton("Check") { checkProgram() },
            buttonWeight()
        )
        toolbar.addView(
            actionButton("Save") { saveLocal() },
            buttonWeight()
        )
        toolbar.addView(
            actionButton("More") { showMore() },
            buttonWeight()
        )

        root.addView(toolbar)

        val secondToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        secondToolbar.addView(
            actionButton("New") { newFile() },
            buttonWeight()
        )
        secondToolbar.addView(
            actionButton("Projects") { showProjects() },
            buttonWeight()
        )
        secondToolbar.addView(
            actionButton("Examples") { showExamples() },
            buttonWeight()
        )
        secondToolbar.addView(
            actionButton("Guide") { showGuide() },
            buttonWeight()
        )

        root.addView(secondToolbar)

        editor = SmartEditText(this).apply {
            setTextColor(0xFFE5EDFA.toInt())
            setHintTextColor(0xFF60718E.toInt())
            setHint("Write your He+ program here...")
            textSize = 14f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(0xFF121B2C.toInt())
            setHorizontallyScrolling(false)
            inputType =
                InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 12

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {}

                override fun afterTextChanged(s: Editable?) {
                    if (!highlighting && s != null) {
                        highlight(s)
                    }
                }
            })
        }

        root.addView(
            editor,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        )

        val outputTitle = TextView(this).apply {
            text = "OUTPUT"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF91A4C4.toInt())
            setPadding(0, dp(4), 0, dp(4))
        }
        root.addView(outputTitle)

        output = TextView(this).apply {
            text = "Ready."
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFB9C8E0.toInt())
            setBackgroundColor(0xFF121B2C.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
            maxLines = 6
            setHorizontallyScrolling(true)
        }

        root.addView(
            output,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(110)
            )
        )

        statusLabel = TextView(this).apply {
            textSize = 11f
            setTextColor(0xFF7186A8.toInt())
            setPadding(0, dp(6), 0, 0)
        }
        root.addView(statusLabel)

        setContentView(root)
        refreshFileLabel()
        setStatus("Ready")
    }

    // ========================================================
    // SYNTAX HIGHLIGHTING
    // ========================================================

    private fun highlight(editable: Editable) {
        highlighting = true

        val text = editable.toString()

        editable.getSpans(
            0,
            editable.length,
            ForegroundColorSpan::class.java
        ).forEach {
            editable.removeSpan(it)
        }

        val patterns = listOf(
            Pair(
                Regex("\\b(show|showInline|askin|fn|send|loop|foreach|stop|skip|classify|extends|bring|init|this)\\b"),
                0xFF78B7FF.toInt()
            ),
            Pair(
                Regex("\\b(true|false|nil)\\b"),
                0xFFC792EA.toInt()
            ),
            Pair(
                Regex("\\b(if|else|and|or|not)\\b"),
                0xFFFFCB6B.toInt()
            ),
            Pair(
                Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'"),
                0xFFC3E88D.toInt()
            ),
            Pair(
                Regex("\\b\\d+(\\.\\d+)?\\b"),
                0xFFF78C6C.toInt()
            )
        )

        for ((pattern, color) in patterns) {
            pattern.findAll(text).forEach { match ->
                editable.setSpan(
                    ForegroundColorSpan(color),
                    match.range.first,
                    match.range.last + 1,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }

        highlighting = false
    }

    // ========================================================
    // UI HELPERS
    // ========================================================

    private fun actionButton(
        label: String,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(0xFFE5EDFA.toInt())
            setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(
                    0xFF24334D.toInt()
                )
            )
            setOnClickListener { action() }
        }
    }

    private fun buttonWeight(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            0,
            dp(44),
            1f
        ).apply {
            marginEnd = dp(4)
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun currentFile(): File {
        return File(projectDir, currentName)
    }

    private fun setStatus(message: String) {
        statusLabel.text = message
    }

    private fun refreshFileLabel() {
        fileLabel.text = "$projectName / $currentName"
    }

        // ========================================================
    // FILE MANAGEMENT
    // ========================================================

    private fun newFile() {
        val input = EditText(this).apply {
            hint = "example.hep"
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle("New file")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                var name = input.text.toString().trim()

                if (name.isEmpty()) {
                    name = "main.hep"
                }

                if (!name.endsWith(".hep")) {
                    name += ".hep"
                }

                if (!name.matches(
                    Regex("[A-Za-z0-9_.-]+\\.hep")
                )) {
                    toast("Invalid filename")
                    return@setPositiveButton
                }

                if (File(projectDir, name).exists()) {
                    toast("File already exists")
                    return@setPositiveButton
                }

                currentName = name
                currentFile().writeText("")
                editor.setText("")
                refreshFileLabel()
                setStatus("Created $name")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showProjects() {
        val projectsRoot = File(filesDir, "projects").apply {
            mkdirs()
        }

        val projects = projectsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.toMutableList()
            ?: mutableListOf()

        if (!projects.contains("default")) {
            projects.add("default")
        }

        val options = projects.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Projects")
            .setItems(options) { _, which ->
                projectName = options[which]
                projectDir.mkdirs()
                currentName = "main.hep"

                val file = currentFile()

                if (!file.exists()) {
                    file.writeText("")
                }

                editor.setText(file.readText())

                getSharedPreferences("heplus", MODE_PRIVATE)
                    .edit()
                    .putString("project", projectName)
                    .putString("file", currentName)
                    .apply()

                refreshFileLabel()
                setStatus("Opened project $projectName")
            }
            .setPositiveButton("New project") { _, _ ->
                createProject()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun createProject() {
        val input = EditText(this).apply {
            hint = "Project name"
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle("Create project")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()

                if (!name.matches(
                    Regex("[A-Za-z0-9_-]+")
                )) {
                    toast("Use letters, numbers, _ or -")
                    return@setPositiveButton
                }

                val folder = File(filesDir, "projects/$name")

                if (folder.exists()) {
                    toast("Project already exists")
                    return@setPositiveButton
                }

                folder.mkdirs()
                projectName = name
                currentName = "main.hep"

                currentFile().writeText(
                    examples["Hello world"]!!
                )

                editor.setText(currentFile().readText())

                getSharedPreferences("heplus", MODE_PRIVATE)
                    .edit()
                    .putString("project", projectName)
                    .putString("file", currentName)
                    .apply()

                refreshFileLabel()
                setStatus("Created project $name")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showProjectFiles() {
        val files = projectDir.listFiles()
            ?.filter {
                it.isFile && it.extension.equals(
                    "hep",
                    ignoreCase = true
                )
            }
            ?.sortedBy { it.name }
            ?: emptyList()

        if (files.isEmpty()) {
            toast("No He+ files in this project")
            return
        }

        val names = files.map { it.name }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Project files")
            .setItems(names) { _, which ->
                openFile(files[which])
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showMore() {
        val options = arrayOf(
            "Open file",
            "Save as",
            "Import file",
            "Project files",
            "About"
        )

        AlertDialog.Builder(this)
            .setTitle("More")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val intent = Intent(
                            Intent.ACTION_OPEN_DOCUMENT
                        ).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                        startActivityForResult(intent, 100)
                    }
                    1 -> saveFileAs()
                    2 -> {
                        val intent = Intent(
                            Intent.ACTION_OPEN_DOCUMENT
                        ).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                        startActivityForResult(intent, 101)
                    }
                    3 -> showProjectFiles()
                    4 -> showAbout()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle("About He+ Studio")
            .setMessage(
                "He+ Studio 0.2.0\n\n" +
                "A development environment for the He+ programming language."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showGuide() {
        val message = """
He+ Studio quick guide

Output:
show("Hello")!

Input:
:: name = askin("Name: ")!

Variables:
:: fixed = 10!
:= changeable = 20!

Condition:
? changeable > fixed {
    show("Greater")!
}
: {
    show("Smaller")!
}

Loop:
loop true {
    show("Running")!
    stop!
}

Function:
fn greet(name) {
    show("Hello " ++ name)!
}

Remember:
Statements end with !
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("He+ Guide")
            .setMessage(message)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showExamples() {
        val names = examples.keys.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Examples")
            .setItems(names) { _, which ->
                val selected = names[which]
                editor.setText(examples[selected])
                currentName = "example.hep"
                refreshFileLabel()
                setStatus("Loaded example: $selected")
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ========================================================
    // OPEN AND SAVE
    // ========================================================

    private fun openFile(file: File) {
        if (!file.exists()) {
            toast("File not found")
            return
        }

        currentName = file.name
        editor.setText(file.readText())
        refreshFileLabel()
        setStatus("Opened ${file.name}")
    }

    private fun saveFileAs() {
        val input = EditText(this).apply {
            setText(currentName)
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle("Save as")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                var name = input.text.toString().trim()

                if (!name.endsWith(".hep")) {
                    name += ".hep"
                }

                if (!name.matches(
                    Regex("[A-Za-z0-9_.-]+\\.hep")
                )) {
                    toast("Invalid filename")
                    return@setPositiveButton
                }

                currentName = name
                saveLocal()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveLocal() {
        try {
            currentFile().writeText(editor.text.toString())

            getSharedPreferences("heplus", MODE_PRIVATE)
                .edit()
                .putString("project", projectName)
                .putString("file", currentName)
                .apply()

            refreshFileLabel()
            setStatus("Saved")
            toast("Saved $currentName")
        } catch (e: Exception) {
            toast("Save failed: ${e.message}")
        }
    }

    private fun saveCurrentSilently() {
        try {
            currentFile().writeText(editor.text.toString())
        } catch (_: Exception) {
        }
    }

        // ========================================================
    // IMPORTING FILES
    // ========================================================

    private fun importUri(uri: Uri) {
        try {
            val name = queryName(uri) ?: "imported.hep"

            val safeName = if (name.endsWith(".hep", true)) {
                name
            } else {
                "$name.hep"
            }

            val destination = File(projectDir, safeName)

            contentResolver.openInputStream(uri)?.use { input ->
                destination.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: throw Exception("Cannot open selected file")

            currentName = safeName
            editor.setText(destination.readText())
            refreshFileLabel()
            setStatus("Imported $safeName")
            toast("File imported")
        } catch (e: Exception) {
            toast("Import failed: ${e.message}")
        }
    }

    private fun queryName(uri: Uri): String? {
        var name: String? = null

        if (uri.scheme == "content") {
            contentResolver.query(
                uri,
                null,
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(
                        OpenableColumns.DISPLAY_NAME
                    )

                    if (index >= 0) {
                        name = cursor.getString(index)
                    }
                }
            }
        }

        if (name == null) {
            name = uri.lastPathSegment
        }

        return name
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (resultCode != RESULT_OK) return

        val uri = data?.data ?: return

        when (requestCode) {
            100, 101 -> importUri(uri)
        }
    }

    // ========================================================
    // PROGRAM CHECKING AND EXECUTION
    // ========================================================

    private fun checkProgram() {
        saveCurrentSilently()

        val source = editor.text.toString()

        setStatus("Checking...")
        output.text = "Checking program..."

        worker.execute {
            try {
                val python = Python.getInstance()
                val module = python.getModule("heplus_android")

                val result = module.callAttr(
                    "check_code",
                    source
                ).toString()

                runOnUiThread {
                    output.text = result
                    setStatus("Check complete")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    output.text =
                        "Check error:\n${e.message}"
                    setStatus("Check failed")
                }
            }
        }
    }

    private fun runProgram() {
        saveCurrentSilently()

        val source = editor.text.toString()

        output.text = "Running..."
        setStatus("Running program...")

        worker.execute {
            executeProgram(source)
        }
    }

    private fun executeProgram(source: String) {
        try {
            val python = Python.getInstance()
            val module = python.getModule("heplus_android")

            val result = module.callAttr(
                "run_code",
                source
            ).toString()

            runOnUiThread {
                output.text = result
                setStatus("Execution finished")
            }
        } catch (e: Exception) {
            runOnUiThread {
                output.text =
                    "Runtime error:\n${e.message}"
                setStatus("Execution failed")
            }
        }
    }

    // ========================================================
    // GENERAL
    // ========================================================

    private fun toast(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onPause() {
        saveCurrentSilently()
        super.onPause()
    }

    override fun onDestroy() {
        saveCurrentSilently()
        worker.shutdown()
        super.onDestroy()
    }
}
