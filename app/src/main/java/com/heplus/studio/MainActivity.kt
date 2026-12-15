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

class MainActivity : Activity() {
    private lateinit var editor: EditText
    private lateinit var output: TextView
    private lateinit var fileLabel: TextView
    private lateinit var statusLabel: TextView
    private var currentName = "main.hep"
    private val worker = Executors.newSingleThreadExecutor()
    private var projectName = "default"
    private val projectDir: File get() = File(filesDir, "projects/$projectName").apply { mkdirs() }
    private var highlighting = false
    private val examples = linkedMapOf(
        "Hello world" to "show(\"Hello from He+ Studio!\")!\n",
        "Variables and math" to ":: language = \"He+\"!\n:= a = 12!\n:= b = 8!\nshow(language ++ \" result: \" ++ (a + b))!\n",
        "Loop" to "foreach n -> [1, 2, 3, 4, 5] {\n    show(n)!\n}\n",
        "Function" to "fn greet(name) {\n    show(\"Hello, \" ++ name ++ \"!\")!\n}\n\ngreet(\"He+ developer\")!\n",
        "Condition" to ":: score = 85!\n? score >= 50 {\n    show(\"Passed!\")!\n}\n: {\n    show(\"Try again!\")!\n}\n"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0B1020.toInt()
        window.navigationBarColor = 0xFF0B1020.toInt()
        window.decorView.systemUiVisibility = 0
        val prefs = getSharedPreferences("heplus", MODE_PRIVATE)
        projectName = prefs.getString("project", "default") ?: "default"
        currentName = prefs.getString("file", "main.hep")?.takeIf { it.matches(Regex("[A-Za-z0-9_.-]+\\.hep", RegexOption.IGNORE_CASE)) } ?: "main.hep"
        buildInterface()
        val starter = File(projectDir, currentName)
        if (!starter.exists()) starter.writeText(examples["Hello world"]!!)
        editor.setText(starter.readText())
        intent?.data?.let { importUri(it) }

        try {
            if (!Python.isStarted()) Python.start(AndroidPlatform(this))
            setStatus("He+ engine ready")
        } catch (e: Throwable) {
            output.text = "Engine startup failed: ${e.javaClass.simpleName}: ${e.message ?: "No details"}"
            setStatus("Engine startup failed")
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            setBackgroundColor(0xFF0B1020.toInt())
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        brand.addView(TextView(this).apply {
            text = "He+ Studio"; textSize = 23f; setTextColor(0xFFF4F7FF.toInt()); typeface = Typeface.DEFAULT_BOLD
        })
        brand.addView(TextView(this).apply {
            text = "CODE • RUN • CREATE"; textSize = 9f; letterSpacing = 1.5f; setTextColor(0xFF7185A7.toInt())
        })
        top.addView(brand)
        top.addView(actionButton("Projects", ::showProjects), LinearLayout.LayoutParams(-2, dp(42)))
        top.addView(actionButton("⋮", ::showMore), LinearLayout.LayoutParams(dp(48), dp(42)))
        root.addView(top)

        fileLabel = TextView(this).apply {
            text = currentName; textSize = 12f; setTextColor(0xFF91A6C8.toInt())
            setPadding(dp(2), dp(8), 0, dp(8))
        }
        root.addView(fileLabel)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("＋ New", ::newFile), buttonWeight())
        actions.addView(actionButton("Open", ::openFile), buttonWeight())
        actions.addView(actionButton("Save", ::saveLocal), buttonWeight())
        actions.addView(actionButton("▶ Run", ::runProgram), buttonWeight())
        root.addView(actions)

        val editorCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121B2C.toInt())
        }
        val editorHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        editorHeader.addView(TextView(this).apply {
            text = "SOURCE EDITOR"; textSize = 10f; letterSpacing = 1.2f
            setTextColor(0xFF8EA4C8.toInt()); typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        editorHeader.addView(actionButton("Examples", ::showExamples), LinearLayout.LayoutParams(-2, dp(34)))
        editorCard.addView(editorHeader)

        editor = EditText(this).apply {
            setTextColor(0xFFE5EDFA.toInt()); setHintTextColor(0xFF60718E.toInt())
            setHint("Write your He+ program here...")
            textSize = 14f; typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(0xFF121B2C.toInt())
            setHorizontallyScrolling(false)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 12
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { if (!highlighting && s != null) highlight(s) }
            })
        }
        editorCard.addView(ScrollView(this).apply { isFillViewport = true; addView(editor) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(editorCard, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(10) })

        val consoleTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        consoleTop.addView(TextView(this).apply {
            text = "CONSOLE"; textSize = 10f; letterSpacing = 1.3f
            setTextColor(0xFF8EA4C8.toInt()); typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        consoleTop.addView(actionButton("Check", ::checkProgram), LinearLayout.LayoutParams(-2, dp(34)))
        consoleTop.addView(actionButton("Clear", { output.text = "Console cleared." }), LinearLayout.LayoutParams(-2, dp(34)))
        root.addView(consoleTop)
        output = TextView(this).apply {
            text = "Ready. Choose an example or write a program, then tap Run."
            textSize = 12f; typeface = Typeface.MONOSPACE; setTextColor(0xFFB9C9E2.toInt())
            setPadding(dp(10), dp(10), dp(10), dp(10)); setBackgroundColor(0xFF121B2C.toInt())
            minHeight = dp(104); setTextIsSelectable(true)
        }
        root.addView(ScrollView(this).apply { addView(output) }, LinearLayout.LayoutParams(-1, dp(130)).apply { topMargin = dp(6) })
        statusLabel = TextView(this).apply {
            text = "He+ v1.0.0 engine  •  Local workspace"; textSize = 10f
            setTextColor(0xFF657B9E.toInt()); setPadding(dp(2), dp(7), 0, 0)
        }
        root.addView(statusLabel)
        setContentView(root)
    }

    private fun highlight(editable: Editable) {
        highlighting = true
        try {
            val text = editable.toString()
            editable.getSpans(0, editable.length, ForegroundColorSpan::class.java).forEach { editable.removeSpan(it) }
            fun paint(regex: String, color: Int) {
                val matcher = Pattern.compile(regex).matcher(text)
                while (matcher.find()) editable.setSpan(ForegroundColorSpan(color), matcher.start(), matcher.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            paint("\\\"(?:\\\\.|[^\\\"\\\\])*\\\"|'(?:\\\\.|[^'\\\\])*'", 0xFF9BD6A5.toInt())
            paint("(?m)#.*$", 0xFF7185A7.toInt())
            paint("\\b(show|showInline|askin|bring|fn|send|classify|extends|this|init|loop|foreach|stop|skip|true|false|nil|and|or|not)\\b", 0xFF83B7FF.toInt())
            paint("(?<![\\w.])\\d+(?:\\.\\d+)?", 0xFFE9BE79.toInt())
            paint("(::|:=)", 0xFFC49BFF.toInt())
        } catch (_: Exception) { }
        highlighting = false
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 11f; minWidth = 0; setPadding(dp(7), 0, dp(7), 0)
        setOnClickListener { action() }
    }
    private fun buttonWeight() = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(4) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun currentFile() = File(projectDir, currentName)
    private fun setStatus(message: String) { statusLabel.text = message }
    private fun refreshFileLabel() { fileLabel.text = "$currentName  •  $projectName" }

    private fun newFile() {
        val input = EditText(this).apply { setSingleLine(); setText("new_file.hep"); hint = "filename.hep" }
        AlertDialog.Builder(this).setTitle("Create He+ file").setView(input)
            .setPositiveButton("Create") { _, _ ->
                var name = input.text.toString().trim().substringAfterLast('/')
                if (name.isBlank()) name = "new_file.hep"
                if (!name.endsWith(".hep", true)) name += ".hep"
                if (!name.matches(Regex("[A-Za-z0-9_.-]+\\.hep", RegexOption.IGNORE_CASE))) { toast("Use letters, numbers, _ or - in filenames."); return@setPositiveButton }
                currentName = name
                if (!currentFile().exists()) currentFile().writeText("# New He+ program\nshow(\"Hello!\")!\n")
                editor.setText(currentFile().readText()); refreshFileLabel(); setStatus("Created $currentName")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showProjects() {
        val projectsRoot = File(filesDir, "projects").apply { mkdirs() }
        val projects = projectsRoot.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name } ?: emptyList()
        val labels = projects.map { if (it.name == projectName) "✓ ${it.name}" else it.name }.toMutableList()
        labels.add("＋ New project")
        labels.add("Browse files in current project")
        AlertDialog.Builder(this).setTitle("Your projects")
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    projects.size -> createProject()
                    projects.size + 1 -> showProjectFiles()
                    else -> {
                        saveCurrentSilently(); projectName = projects[which].name
                        getSharedPreferences("heplus", MODE_PRIVATE).edit().putString("project", projectName).apply()
                        val main = File(projectDir, "main.hep")
                        if (!main.exists()) main.writeText(examples["Hello world"]!!)
                        currentName = if (File(projectDir, currentName).exists()) currentName else "main.hep"
                        editor.setText(File(projectDir, currentName).readText()); refreshFileLabel()
                        setStatus("Opened project: $projectName")
                    }
                }
            }.setNegativeButton("Close", null).show()
    }

    private fun createProject() {
        val input = EditText(this).apply { setSingleLine(); setText("my_project"); hint = "project_name" }
        AlertDialog.Builder(this).setTitle("Create project").setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (!name.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { toast("Use 1–40 letters, numbers, _ or -."); return@setPositiveButton }
                saveCurrentSilently(); projectName = name
                getSharedPreferences("heplus", MODE_PRIVATE).edit().putString("project", projectName).apply()
                val main = File(projectDir, "main.hep")
                if (!main.exists()) main.writeText(examples["Hello world"]!!)
                currentName = "main.hep"; editor.setText(main.readText()); refreshFileLabel()
                setStatus("Created project: $projectName")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showProjectFiles() {
        val files = projectDir.listFiles()?.filter { it.isFile && it.extension.equals("hep", true) }?.sortedBy { it.name } ?: emptyList()
        val labels = (files.map { it.name } + "＋ New file")
        AlertDialog.Builder(this).setTitle("Files • $projectName")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == files.size) newFile() else {
                    saveCurrentSilently(); currentName = files[which].name
                    editor.setText(files[which].readText()); refreshFileLabel(); setStatus("Opened $currentName")
                }
            }.setNegativeButton("Close", null).show()
    }

    private fun showMore() {
        val options = arrayOf("Syntax guide", "About He+ Studio", "Export current file")
        AlertDialog.Builder(this).setTitle("He+ Studio").setItems(options) { _, which ->
            when (which) {
                0 -> showGuide()
                1 -> AlertDialog.Builder(this).setTitle("He+ Studio 0.2.0").setMessage("A standalone Android workspace powered by the He+ v1.0.0 interpreter. Your code stays in the app's local workspace unless you export it.").setPositiveButton("OK", null).show()
                2 -> saveFileAs()
            }
        }.show()
    }

    private fun showGuide() {
        val reference = try { assets.open("heplus_language_reference.txt").bufferedReader().use { it.readText() } }
        catch (_: Exception) { "He+ v1.0.0 language reference is not available." }
        val body = TextView(this).apply {
            text = reference; textSize = 13f; typeface = Typeface.MONOSPACE
            setTextColor(0xFFE0E9F8.toInt()); setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        AlertDialog.Builder(this).setTitle("He+ language reference")
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Close", null).show()
    }

    private fun showExamples() {
        val names = examples.keys.toTypedArray()
        AlertDialog.Builder(this).setTitle("Load example").setItems(names) { _, which ->
            editor.setText(examples[names[which]]); currentName = "${names[which].lowercase().replace(' ', '_')}.hep"
            refreshFileLabel(); saveCurrentSilently(); setStatus("Loaded example: ${names[which]}")
        }.setNegativeButton("Cancel", null).show()
    }

    private fun openFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "application/octet-stream", "application/x-heplus"))
        }
        startActivityForResult(i, 10)
    }

    private fun saveFileAs() {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, if (currentName.endsWith(".hep")) currentName else "$currentName.hep")
        }
        startActivityForResult(i, 11)
    }

    private fun saveLocal() { saveCurrentSilently(); output.text = "Saved to app workspace: ${currentFile().absolutePath}"; setStatus("Saved • $currentName") }
    private fun saveCurrentSilently() { try { currentFile().writeText(editor.text.toString()) } catch (e: Exception) { output.text = "Save failed: ${e.message}" } }

    private fun importUri(uri: Uri) {
        try {
            val name = queryName(uri) ?: "opened.hep"
            currentName = if (name.endsWith(".hep", true)) name else "$name.hep"
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            editor.setText(text); currentFile().writeText(text); refreshFileLabel(); setStatus("Imported $currentName")
        } catch (e: Exception) { output.text = "Open failed: ${e.message}" }
    }

    private fun queryName(uri: Uri): String? = contentResolver.query(uri, null, null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
    }

    @Deprecated("Legacy document picker callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK || data?.data == null) return
        val uri = data.data!!
        if (requestCode == 10) importUri(uri)
        if (requestCode == 11) try {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(editor.text.toString()) }
            output.text = "Exported successfully."; setStatus("Exported $currentName")
        } catch (e: Exception) { output.text = "Export failed: ${e.message}" }
    }

    private fun checkProgram() {
        val source = editor.text.toString(); output.text = "Checking syntax..."
        worker.execute {
            val result = try { Python.getInstance().getModule("heplus_android").callAttr("check_source", source).toString() }
            catch (e: Exception) { "Engine error: ${e.message}" }
            runOnUiThread { output.text = result; setStatus(if (result.startsWith("Syntax OK")) "Syntax check passed" else "Syntax check found an issue") }
        }
    }

    private fun runProgram() {
        val source = editor.text.toString()
        if (Regex("\\baskin\\s*\\(").containsMatchIn(source)) {
            val values = EditText(this).apply {
                hint = "Enter one input value per line"; minLines = 3; gravity = Gravity.TOP
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }
            AlertDialog.Builder(this).setTitle("Program input").setMessage("This program uses askin(). Enter its input values below, one per line.")
                .setView(values).setPositiveButton("Run") { _, _ -> executeProgram(source, values.text.toString()) }
                .setNegativeButton("Cancel", null).show()
        } else executeProgram(source, "")
    }

    private fun executeProgram(source: String, inputText: String) {
        saveCurrentSilently(); output.text = "Running $currentName..."
        worker.execute {
            val result = try {
                Python.getInstance().getModule("heplus_android").callAttr("run_source", source, projectDir.absolutePath, inputText).toString()
            } catch (e: Exception) { "App runtime error: ${e.message}" }
            runOnUiThread { output.text = if (result.isBlank()) "Program finished. (No output)" else result; setStatus("Finished • $currentName") }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onPause() {
        if (::editor.isInitialized) {
            saveCurrentSilently()
            getSharedPreferences("heplus", MODE_PRIVATE).edit()
                .putString("project", projectName).putString("file", currentName).apply()
        }
        super.onPause()
    }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
