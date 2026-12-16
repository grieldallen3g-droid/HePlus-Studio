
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

    private fun selectionRange(): Pair<Int, Int> {
        val start = selectionStart.coerceIn(0, text.length)
        val end = selectionEnd.coerceIn(0, text.length)
        return minOf(start, end) to maxOf(start, end)
    }

    private fun replaceSelection(value: String): Int {
        val (start, end) = selectionRange()
        text.replace(start, end, value)
        return start
    }

    fun insertToolbarText(value: String) {
        val start = replaceSelection(value)
        setSelection((start + value.length).coerceIn(0, text.length))
    }

    fun insertPairFromToolbar(value: String) {
        val start = replaceSelection(value)
        setSelection((start + 1).coerceIn(0, text.length))
    }

    private fun insertAtCursor(value: String) {
        insertToolbarText(value)
    }

    // ========================================================
    // TYPED CHARACTER PAIRING
    // ========================================================

    private fun handleTypedCharacter(value: String): Boolean {
        if (value.length != 1) return false

        val typed = value[0]
        val (start, end) = selectionRange()

        // Skip over an existing closing character.
        if (typed in ")}]\"'" &&
            start == end &&
            start < text.length &&
            text[start] == typed
        ) {
            setSelection(start + 1)
            return true
        }

        val closing = pairs[typed] ?: return false

        // Insert both characters and leave the cursor inside.
        text.replace(start, end, "$typed$closing")
        setSelection(start + 1)
        return true
    }

    // ========================================================
    // SMART ENTER
    // ========================================================

    private fun handleNewline(): Boolean {
        val (cursor, end) = selectionRange()
        val content = text.toString()

        val lineStart =
            content.lastIndexOf('\n', cursor - 1) + 1

        val before = content.substring(lineStart, cursor)
        val after = content.substring(end)

        val indent = before.takeWhile {
            it == ' ' || it == '\t'
        }

        val trimmed = before.trimEnd()
        val nextChar = after.firstOrNull()

        // Pressing Enter between {} creates an indented blank line.
        if (trimmed.endsWith("{") && nextChar == '}') {
            val innerIndent = indent + " ".repeat(indentSize)
            val insertion = "\n$innerIndent\n$indent"

            insertAtCursor(insertion)
            setSelection(cursor + 1 + innerIndent.length)
            return true
        }

        // Dedent when creating a line immediately before a closer.
        if (before.all { it == ' ' || it == '\t' } &&
            nextChar in listOf('}', ')', ']')
        ) {
            val reducedIndent = if (indent.length >= indentSize) {
                indent.dropLast(indentSize)
            } else {
                ""
            }

            insertAtCursor("\n$reducedIndent")
            return true
        }

        // Continue the current indentation.
        val extraIndent =
            if (trimmed.endsWith("{") || trimmed.endsWith(":")) {
                " ".repeat(indentSize)
            } else {
                ""
            }

        insertAtCursor("\n$indent$extraIndent")
        return true
    }

    // ========================================================
    // SMART BACKSPACE
    // ========================================================

    private fun handleBackspace(): Boolean {
        val (cursor, end) = selectionRange()

        if (cursor != end || cursor <= 0) return false

        val previous = text[cursor - 1]
        val next = if (cursor < text.length) {
            text[cursor]
        } else {
            '\u0000'
        }

        // Delete both characters of an empty pair.
        if (pairs[previous] == next) {
            text.delete(cursor - 1, cursor + 1)
            setSelection(cursor - 1)
            return true
        }

        // Remove one indentation level.
        val lineStart =
            text.toString().lastIndexOf('\n', cursor - 1) + 1

        val before = text.substring(lineStart, cursor)

        if (before.isNotEmpty() &&
            before.all { it == ' ' || it == '\t' }
        ) {
            val removeCount = minOf(indentSize, before.length)
            text.delete(cursor - removeCount, cursor)
            setSelection(cursor - removeCount)
            return true
        }

        return false
    }

    // ========================================================
    // KEYBOARD CONNECTION
    // ========================================================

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

                if (value == "\n" ||
                    value == "\r" ||
                    value == "\r\n"
                ) {
                    return handleNewline()
                }

                if (value == "\t") {
                    insertAtCursor(" ".repeat(indentSize))
                    return true
                }

                if (handleTypedCharacter(value)) {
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

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_TAB -> {
                            insertAtCursor(" ".repeat(indentSize))
                            return true
                        }

                        KeyEvent.KEYCODE_ENTER -> {
                            return handleNewline()
                        }

                        KeyEvent.KEYCODE_DEL -> {
                            if (handleBackspace()) return true
                        }
                    }
                }

                return super.sendKeyEvent(event)
            }
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent
    ): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_TAB -> {
                insertAtCursor(" ".repeat(indentSize))
                return true
            }

            KeyEvent.KEYCODE_ENTER -> {
                return handleNewline()
            }

            KeyEvent.KEYCODE_DEL -> {
                if (handleBackspace()) return true
            }
        }

        return super.onKeyDown(keyCode, event)
    }
}

// ============================================================
// MAIN ACTIVITY
// ============================================================

class MainActivity : Activity() {

    private lateinit var editor: SmartEditText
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
        "Hello world" to
            "show(\"Hello from He+ Studio!\")!\n",

        "Variables and math" to
            ":: language = \"He+\"!\n" +
            ":= a = 12!\n" +
            ":= b = 8!\n" +
            "show(language ++ \" result: \" ++ (a + b))!\n",

        "Loop" to
            "foreach n -> [1, 2, 3, 4, 5] {\n" +
            "    show(n)!\n" +
            "}\n",

        "Function" to
            "fn greet(name) {\n" +
            "    show(\"Hello, \" ++ name ++ \"!\")!\n" +
            "}\n\n" +
            "greet(\"He+ developer\")!\n",

        "Condition" to
            ":: score = 85!\n" +
            "? score >= 50 {\n" +
            "    show(\"Passed!\")!\n" +
            "}\n" +
            ": {\n" +
            "    show(\"Try again!\")!\n" +
            "}\n"
    )

    // ========================================================
    // STARTUP
    // ========================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = 0xFF0B1020.toInt()
        window.navigationBarColor = 0xFF0B1020.toInt()
        window.decorView.systemUiVisibility = 0

        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }

        val prefs =
            getSharedPreferences("heplus", MODE_PRIVATE)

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

        intent?.data?.let {
            importUri(it)
        }
    }

    
    // ========================================================
    // INTERFACE
    // ========================================================

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 10, 12, 8)
            setBackgroundColor(0xFF0B1020.toInt())
        }

        val header = TextView(this).apply {
            text = "He+ Studio"
            textSize = 23f
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }

        root.addView(header)

        fileLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF9CA3AF.toInt())
            setPadding(0, 3, 0, 10)
        }

        root.addView(fileLabel)

        // Main actions
        val mainActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        mainActions.addView(
            actionButton("Run") { runProgram() },
            buttonWeight()
        )
        mainActions.addView(
            actionButton("Check") { checkProgram() },
            buttonWeight()
        )
        mainActions.addView(
            actionButton("Save") { saveLocal() },
            buttonWeight()
        )
        mainActions.addView(
            actionButton("More") { showMore() },
            buttonWeight()
        )

        root.addView(mainActions)

        // Navigation actions
        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 5, 0, 8)
        }

        navigation.addView(
            actionButton("New") { newFile() },
            buttonWeight()
        )
        navigation.addView(
            actionButton("Projects") { showProjects() },
            buttonWeight()
        )
        navigation.addView(
            actionButton("Examples") { showExamples() },
            buttonWeight()
        )
        navigation.addView(
            actionButton("Guide") { showGuide() },
            buttonWeight()
        )

        root.addView(navigation)

        // Editor heading
        val editorTitle = TextView(this).apply {
            text = "EDITOR"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF93C5FD.toInt())
            setPadding(2, 3, 2, 5)
        }

        root.addView(editorTitle)

        // ====================================================
        // CODING TOOLBAR
        // ====================================================

        val keyboardScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(0xFF172033.toInt())
            setPadding(3, 4, 3, 4)
        }

        val keyboardRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val codingKeys = listOf(
            "Tab" to "    ",
            "←" to "__LEFT__",
            "→" to "__RIGHT__",
            "()" to "()",
            "[]" to "[]",
            "{}" to "{}",
            "\"\"" to "\"\"",
            "''" to "''",
            "=" to "=",
            "+" to "+",
            "-" to "-",
            "*" to "*",
            "/" to "/",
            ":" to ":",
            ";" to ";",
            "!" to "!",
            "->" to "->",
            "++" to "++",
            "&&" to "&&",
            "|>" to "|>",
            "~=" to "~="
        )

        for ((label, value) in codingKeys) {
            val key = Button(this).apply {
                text = label
                textSize = 13f
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                setPadding(11, 5, 11, 5)

                setTextColor(0xFFE5E7EB.toInt())
                setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(
                        0xFF263449.toInt()
                    )
                )
            }

            key.setOnClickListener {
                when (value) {
                    "__LEFT__" -> {
                        val position =
                            (editor.selectionStart - 1)
                                .coerceAtLeast(0)

                        editor.setSelection(position)
                    }

                    "__RIGHT__" -> {
                        val position =
                            (editor.selectionEnd + 1)
                                .coerceAtMost(editor.text.length)

                        editor.setSelection(position)
                    }

                    "()", "[]", "{}", "\"\"", "''" -> {
                        editor.insertPairFromToolbar(value)
                    }

                    else -> {
                        editor.insertToolbarText(value)
                    }
                }

                editor.requestFocus()
            }

            val keyParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(2, 0, 2, 0)
            }

            keyboardRow.addView(key, keyParams)
        }

        keyboardScroll.addView(keyboardRow)
        root.addView(keyboardScroll)

        // ====================================================
        // CODE EDITOR
        // ====================================================

        editor = SmartEditText(this).apply {
            textSize = 15f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFE5E7EB.toInt())
            setHintTextColor(0xFF64748B.toInt())
            hint = "Write your He+ code here..."
            gravity = Gravity.TOP or Gravity.START
            setPadding(10, 10, 10, 10)
            setBackgroundColor(0xFF111827.toInt())

            inputType =
                InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

            isSingleLine = false
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setHorizontallyScrolling(false)
        }

        editor.addTextChangedListener(object : TextWatcher {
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

        val editorParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ).apply {
            setMargins(0, 5, 0, 8)
        }

        root.addView(editor, editorParams)

        // ====================================================
        // OUTPUT
        // ====================================================

        val outputTitle = TextView(this).apply {
            text = "OUTPUT"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF86EFAC.toInt())
            setPadding(2, 2, 2, 5)
        }

        root.addView(outputTitle)

        output = TextView(this).apply {
            text = "Ready."
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFD1D5DB.toInt())
            setPadding(9, 8, 9, 8)
            setBackgroundColor(0xFF111827.toInt())
            maxLines = 7
            minLines = 3
        }

        root.addView(
            output,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        statusLabel = TextView(this).apply {
            textSize = 11f
            setTextColor(0xFF9CA3AF.toInt())
            setPadding(2, 7, 2, 2)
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

        try {
            val original = editable.toString()

            editable.getSpans(
                0,
                editable.length,
                ForegroundColorSpan::class.java
            ).forEach {
                editable.removeSpan(it)
            }

            fun colorMatches(
                regex: Regex,
                color: Int
            ) {
                for (match in regex.findAll(original)) {
                    editable.setSpan(
                        ForegroundColorSpan(color),
                        match.range.first,
                        match.range.last + 1,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }

            colorMatches(
                Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'"),
                0xFF86EFAC.toInt()
            )

            colorMatches(
                Regex("\\b(show|showInline|askin|fn|send|loop|foreach|classify|extends|this|init|bring|stop|skip)\\b"),
                0xFFC4B5FD.toInt()
            )

            colorMatches(
                Regex("\\b(true|false|nil)\\b"),
                0xFFF9A8D4.toInt()
            )

            colorMatches(
                Regex("(?<![A-Za-z_])\\d+(\\.\\d+)?"),
                0xFFFCD34D.toInt()
            )

            colorMatches(
                Regex("::|:=|\\+=|-=|\\*=|/=|%=|~=|==|!=|>=|<=|&&|\\|>|\\+\\+|->"),
                0xFF93C5FD.toInt()
            )

            colorMatches(
                Regex("(?m)//.*$"),
                0xFF6B7280.toInt()
            )
        } finally {
            highlighting = false
        }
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
            textSize = 12f
            isAllCaps = false
            setOnClickListener { action() }
        }
    }

    private fun buttonWeight(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        ).apply {
            setMargins(2, 0, 2, 0)
        }
    }

    private fun refreshFileLabel() {
        fileLabel.text = "$projectName / $currentName"
    }

    private fun setStatus(message: String) {
        statusLabel.text = "● $message"
    }

    private fun currentFile(): File {
        return File(projectDir, currentName)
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
            .setMessage("Enter a filename")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                var name = input.text.toString().trim()

                if (name.isEmpty()) {
                    name = "new_file.hep"
                }

                if (!name.endsWith(".hep")) {
                    name += ".hep"
                }

                if (!name.matches(
                        Regex("[A-Za-z0-9_.-]+\\.hep")
                    )
                ) {
                    toast("Invalid filename")
                    return@setPositiveButton
                }

                saveCurrentSilently()
                currentName = name

                val file = currentFile()

                if (!file.exists()) {
                    file.writeText("")
                }

                editor.setText(file.readText())
                refreshFileLabel()
                setStatus("New file created")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showProjects() {
        val projectsRoot = File(filesDir, "projects")
        projectsRoot.mkdirs()

        val projects = projectsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.toMutableList()
            ?: mutableListOf()

        if (!projects.contains("default")) {
            projects.add(0, "default")
        }

        val options = projects.toMutableList().apply {
            add("Create new project...")
        }

        AlertDialog.Builder(this)
            .setTitle("Projects")
            .setItems(options.toTypedArray()) { _, which ->
                val selected = options[which]

                if (selected == "Create new project...") {
                    createProject()
                } else {
                    saveCurrentSilently()
                    projectName = selected

                    val projectFiles = projectDir
                        .listFiles()
                        ?.filter {
                            it.isFile && it.extension == "hep"
                        }

                    currentName =
                        projectFiles?.firstOrNull()?.name ?: "main.hep"

                    if (!currentFile().exists()) {
                        currentFile().writeText("")
                    }

                    editor.setText(currentFile().readText())
                    refreshFileLabel()
                    setStatus("Project: $projectName")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun createProject() {
        val input = EditText(this).apply {
            hint = "project_name"
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle("Create project")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()

                if (!name.matches(Regex("[A-Za-z0-9_-]+"))) {
                    toast("Invalid project name")
                    return@setPositiveButton
                }

                saveCurrentSilently()

                projectName = name
                currentName = "main.hep"

                projectDir.mkdirs()

                if (!currentFile().exists()) {
                    currentFile().writeText("")
                }

                editor.setText(currentFile().readText())
                refreshFileLabel()
                setStatus("Created project $name")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showProjectFiles() {
        val files = projectDir.listFiles()
            ?.filter {
                it.isFile && it.extension == "hep"
            }
            ?.sortedBy { it.name }
            ?: emptyList()

        if (files.isEmpty()) {
            toast("No He+ files in this project")
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Project files")
            .setItems(files.map { it.name }.toTypedArray()) { _, which ->
                saveCurrentSilently()
                openFile(files[which])
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    
    // ========================================================
    // MORE MENU
    // ========================================================

    private fun showMore() {
        val options = arrayOf(
            "Open project file",
            "Save as",
            "Import file",
            "Export file",
            "Code snippets",
            "About He+ Studio"
        )

        AlertDialog.Builder(this)
            .setTitle("More")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showProjectFiles()
                    1 -> saveFileAs()
                    2 -> openImportPicker()
                    3 -> openExportPicker()
                    4 -> showCodeOptions()
                    5 -> showAbout()
                }
            }
            .show()
    }

    // ========================================================
    // CODE SNIPPETS
    // ========================================================

    private fun showCodeOptions() {
        val snippets = linkedMapOf(
            "If condition" to
                "? condition {\n" +
                "    show(\"True\")!\n" +
                "}\n",

            "If / else" to
                "? condition {\n" +
                "    show(\"True\")!\n" +
                "}\n" +
                ": {\n" +
                "    show(\"False\")!\n" +
                "}\n",

            "While loop" to
                "loop condition {\n" +
                "    show(\"Looping\")!\n" +
                "}\n",

            "Foreach loop" to
                "foreach item -> [1, 2, 3] {\n" +
                "    show(item)!\n" +
                "}\n",

            "Function" to
                "fn greet(name) {\n" +
                "    show(\"Hello, \" ++ name)!\n" +
                "}\n\n" +
                "greet(\"Developer\")!\n",

            "Variable" to
                ":: fixedValue = 10!\n" +
                ":= changeableValue = 20!\n",

            "Input" to
                ":: name = askin(\"Your name: \")!\n" +
                "show(\"Hello, \" ++ name)!\n",

            "Class" to
                "classify Player {\n" +
                "    init(name) {\n" +
                "        this.name = name!\n" +
                "    }\n" +
                "}\n"
        )

        val names = snippets.keys.toList()

        AlertDialog.Builder(this)
            .setTitle("Code snippets")
            .setItems(names.toTypedArray()) { _, which ->
                val selected = names[which]
                val code = snippets[selected] ?: return@setItems

                editor.insertToolbarText(code)
                editor.requestFocus()
                setStatus("Inserted: $selected")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle("About He+ Studio")
            .setMessage(
                "He+ Studio\n\n" +
                "A mobile development environment for the He+ " +
                "programming language.\n\n" +
                "Write, check, and run He+ programs directly " +
                "on your Android device."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    // ========================================================
    // GUIDE
    // ========================================================

    private fun showGuide() {
        val guide = """
            HE+ QUICK GUIDE

            OUTPUT
            show("Hello!")!

            VARIABLES
            :: fixed = 10!
            := changeable = 20!

            INPUT
            :: name = askin("Name: ")!

            CONDITIONS
            ? value >= 10 {
                show("Yes!")!
            }
            : {
                show("No!")!
            }

            LOOPS
            loop condition {
                show("Looping")!
            }

            FOREACH
            foreach item -> [1, 2, 3] {
                show(item)!
            }

            FUNCTIONS
            fn greet(name) {
                show("Hello " ++ name)!
            }

            greet("Developer")!

            RETURN
            fn add(a, b) {
                send a + b
            }

            IMPORT
            bring math!

            OPERATORS
            +  -  *  /  //  %  **
            ==  !=  ~=  >  <  >=  <=
            &&  |  ~  ++  |>
            +=  -=  *=  /=  %=

            STATEMENT TERMINATOR
            Use ! at the end of statements.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("He+ Guide")
            .setMessage(guide)
            .setPositiveButton("Close", null)
            .show()
    }

    // ========================================================
    // EXAMPLES
    // ========================================================

    private fun showExamples() {
        val names = examples.keys.toList()

        AlertDialog.Builder(this)
            .setTitle("Code examples")
            .setItems(names.toTypedArray()) { _, which ->
                val selected = names[which]
                val code = examples[selected] ?: return@setItems

                editor.setText(code)
                currentName = "example.hep"
                refreshFileLabel()
                setStatus("Loaded example: $selected")
            }
            .setNegativeButton("Cancel", null)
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
                    )
                ) {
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

    private fun openImportPicker() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }

            startActivityForResult(intent, 100)
        } catch (e: Exception) {
            toast("Cannot open file picker: ${e.message}")
        }
    }

    private fun importUri(uri: Uri) {
        try {
            val name = queryName(uri) ?: "imported.hep"

            val safeName = if (name.endsWith(".hep", true)) {
                name
            } else {
                "$name.hep"
            }

            if (!safeName.matches(
                    Regex("[A-Za-z0-9_.-]+\\.hep")
                )
            ) {
                throw Exception("Invalid filename")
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

    // ========================================================
    // EXPORTING FILES
    // ========================================================

    private fun openExportPicker() {
        try {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, currentName)
            }

            startActivityForResult(intent, 101)
        } catch (e: Exception) {
            toast("Cannot export file: ${e.message}")
        }
    }

    private fun exportUri(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(
                    editor.text.toString().toByteArray(Charsets.UTF_8)
                )
            } ?: throw Exception("Cannot create output file")

            setStatus("Exported $currentName")
            toast("File exported")
        } catch (e: Exception) {
            toast("Export failed: ${e.message}")
        }
    }

    // ========================================================
    // FILE PICKER RESULT
    // ========================================================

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
            100 -> importUri(uri)
            101 -> exportUri(uri)
        }
    }

    // ========================================================
    // PROGRAM CHECKING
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
                    "check_source",
                    source
                ).toString()

                runOnUiThread {
                    output.text = result
                    setStatus("Check complete")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    output.text = "Check error:\n${e.message}"
                    setStatus("Check failed")
                }
            }
        }
    }

    // ========================================================
    // PROGRAM EXECUTION
    // ========================================================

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
                "run_source",
                source,
                projectDir.absolutePath,
                ""
            ).toString()

            runOnUiThread {
                output.text = result
                setStatus("Execution finished")
            }
        } catch (e: Exception) {
            runOnUiThread {
                output.text = "Runtime error:\n${e.message}"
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
