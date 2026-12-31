package com.example.llvmstudio

import android.app.Activity
import android.os.Bundle
import android.content.res.Configuration
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.io.File
import java.io.InputStreamReader
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var output: EditText
    private lateinit var pathLabel: TextView
    private lateinit var saveHexButton: Button
    private var selectedFile: Uri? = null
    private var isInspectorVisible = false
    private var pendingInspectionMode: Int? = null
    private var pendingHexBytes: ByteArray? = null
    private var pendingHexSource: Uri? = null
    private var pendingHexOriginalPrefixSize = 0
    private var previewByteCount = 0
    private var hexOriginalPrefixSize = 0

    // Disk-backed inspection output paging for large ELF/SO files.
    private var inspectionOutputFile: File? = null
    private var outputPageStart = 0L
    private var outputPageEnd = 0L
    private var inspectionExitCode = -1
    private val outputPageSize = 48 * 1024
    private val outputPageHistory = mutableListOf<Long>()

    // Large-file processing controls.
    @Volatile private var inspectionRunning = false
    @Volatile private var inspectionCancelled = false
    @Volatile private var activeProcess: Process? = null
    private lateinit var progressBar: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var cancelInspectionButton: Button

    private lateinit var stringMinLengthInput: EditText
    private lateinit var pageInfo: TextView
    private lateinit var previousPageButton: Button
    private lateinit var nextPageButton: Button

    // Search, address navigation and session bookmarks.
    private lateinit var searchInput: EditText
    private lateinit var jumpInput: EditText
    private lateinit var searchStatus: TextView
    private val searchMatches = mutableListOf<Long>()
    private var searchIndex = -1
    @Volatile private var searchGeneration = 0L
    private val outputBookmarks = mutableListOf<Pair<String, Long>>()

    private val pickFile = 1001
    private val saveFile = 1002
    private val assemblyOpenFile = 1003
    private val assemblySaveFile = 1004
    private val assemblyCompileSaveFile = 1008
    private var pendingAssemblyObjectFile: File? = null
    private lateinit var assemblyResultView: TextView
    private val luaOpenFile = 1005
    private val luaSaveFile = 1006
    private val luaCompileSaveFile = 1007
    private lateinit var assemblyCodeEditor: EditText
    private var pendingAssemblyText: String? = null

    private lateinit var luaCodeEditor: EditText
    private lateinit var luaResultView: TextView
    private var isLuaEditorVisible = false
    private var isAssemblyEditorVisible = false
    private var pendingLuaText: String? = null
    private var pendingLuaOutputFile: File? = null


    private val bg = Color.rgb(12, 18, 35)
    private val panel = Color.rgb(25, 35, 57)
    private val blue = Color.rgb(35, 125, 245)
    private val green = Color.rgb(24, 165, 105)
    private val purple = Color.rgb(130, 75, 220)
    private val orange = Color.rgb(225, 125, 35)
    private val pink = Color.rgb(205, 65, 130)
    private val cyan = Color.rgb(20, 155, 175)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWorkspaceFullscreen()
        showInspector(autoPick = false)
    }

    private fun enableWorkspaceFullscreen() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableWorkspaceFullscreen()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        if (isLuaEditorVisible) {
            val oldLuaText = luaCodeEditor.text.toString()
            showLuaEditor()
            luaCodeEditor.setText(oldLuaText)
            return
        }

        if (isAssemblyEditorVisible) {
            val oldAssemblyText = assemblyCodeEditor.text.toString()
            showAssemblyEditor()
            assemblyCodeEditor.setText(oldAssemblyText)
            return
        }

        if (!isInspectorVisible) {
            showHome()
            return
        }

        val oldOutput = if (::output.isInitialized)
            output.text.toString() else ""
        val oldSearch = if (::searchInput.isInitialized)
            searchInput.text.toString() else ""
        val oldJump = if (::jumpInput.isInitialized)
            jumpInput.text.toString() else ""
        val oldStatus = if (::searchStatus.isInitialized)
            searchStatus.text.toString() else "Search ready."

        showInspector(autoPick = false)

        selectedFile?.let {
            pathLabel.text = "📂  " + getDisplayName(it)
        }

        output.setText(oldOutput)
        searchInput.setText(oldSearch)
        jumpInput.setText(oldJump)
        searchStatus.text = oldStatus

        saveHexButton.isEnabled = previewByteCount > 0
        saveHexButton.alpha = if (previewByteCount > 0) 1f else 0.55f

        if (inspectionOutputFile?.exists() == true) {
            showOutputPage(outputPageStart)
        }

        if (inspectionRunning) {
            progressText.text = "Inspection continues..."
            progressBar.isIndeterminate = true
            cancelInspectionButton.isEnabled = true
            cancelInspectionButton.alpha = 1f
        }
    }


    private fun showHome() {
        isLuaEditorVisible = false
        isAssemblyEditorVisible = false
        isInspectorVisible = false
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 16, 14, 12)
            setBackgroundColor(bg)
        }

        val title = TextView(this).apply {
            text = "⚡ LLVM Studio"
            textSize = 27f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(90, 175, 255))
            setPadding(4, 12, 4, 5)
        }

        val subtitle = TextView(this).apply {
            text = "ARM64 REVERSE ENGINEERING STUDIO"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(4, 4, 4, 18)
        }

        root.addView(title, matchWrap())
        root.addView(subtitle, matchWrap())

        val items = listOf(
            "File Explorer", "Functions",
            "Disassembler", "Code Search",
            "Assembly Editor", "HEX Editor",
            "Call Graph", "Compare",
            "Terminal", "Build .so",
            "Debugger", "ELF Analyzer",
            "String Analyzer", "Lua Compiler"
        )

        val colors = listOf(
            blue, purple, green, cyan,
            orange, pink, purple, blue,
            cyan, green, orange, pink,
            purple, purple
        )

        val scroll = ScrollView(this)
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        items.chunked(2).forEachIndexed { index, pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            pair.forEachIndexed { position, label ->
                val itemIndex = index * 2 + position
                val button = makeButton(
                    label,
                    colors[itemIndex]
                )

                val params = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    setMargins(4, 5, 4, 5)
                }

                button.setOnClickListener {
                    when (label) {
                        "File Explorer" -> showInspector()
                        "Disassembler" -> showInspector(0)
                        "Functions" -> showInspector(5)
                        "String Analyzer" -> showInspector(7)
                        else -> showFeature(label)
                    }
                }

                row.addView(button, params)
            }

            menu.addView(row, matchWrap())
        }

        scroll.addView(menu)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val footer = TextView(this).apply {
            text = "LLVM 21  •  AArch64  •  ELF Tools"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(4, 12, 4, 4)
        }

        root.addView(footer, matchWrap())


        setContentView(root)
    }


    private fun showAssemblyEditor() {
        isLuaEditorVisible = false
        isAssemblyEditorVisible = true
        isInspectorVisible = false

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
            setBackgroundColor(bg)
        }

        val heading = TextView(this).apply {
            text = "LLVM Studio / AArch64 Assembly Editor"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(90, 175, 255))
            setPadding(4, 6, 4, 8)
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val open = makeCompactButton("OPEN .S", blue)
        open.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, assemblyOpenFile)
        }

        val saveAs = makeCompactButton("SAVE .S", green)
        saveAs.setOnClickListener {
            pendingAssemblyText = assemblyCodeEditor.text.toString()
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "untitled.s")
            }
            startActivityForResult(intent, assemblySaveFile)
        }

        val assemble = makeCompactButton("ASSEMBLE .O", purple)
        assemble.setOnClickListener {
            val sourceText = assemblyCodeEditor.text.toString()
            if (sourceText.isBlank()) {
                assemblyResultView.text = "Assembly source is empty."
                return@setOnClickListener
            }

            val workDir = File(cacheDir, "assembly-work").apply { mkdirs() }
            val source = File(workDir, "source.s")
            val output = File(workDir, "output.o")
            val log = File(workDir, "assembler-output.txt")

            try {
                source.writeText(sourceText, Charsets.UTF_8)
                output.delete()
                log.delete()
            } catch (e: Exception) {
                assemblyResultView.text = "Source error: ${e.message}"
                return@setOnClickListener
            }

            assemble.isEnabled = false
            assemblyResultView.text = "Assembling AArch64 source..."

            thread {
                val result = try {
                    val process = ProcessBuilder(
                        File(applicationInfo.nativeLibraryDir, "libllvm-mc.so").absolutePath,
                        "-triple=aarch64-linux-android",
                        "-filetype=obj",
                        source.absolutePath,
                        "-o",
                        output.absolutePath
                    ).directory(workDir)
                        .redirectErrorStream(true)
                        .redirectOutput(log)
                        .apply {
                            environment()["LD_LIBRARY_PATH"] =
                                applicationInfo.nativeLibraryDir
                        }
                        .start()

                    val finished = process.waitFor(
                        60, java.util.concurrent.TimeUnit.SECONDS
                    )

                    if (!finished) {
                        process.destroyForcibly()
                        process.waitFor()
                        Pair(124, "Assembler timed out after 60 seconds.")
                    } else {
                        Pair(
                            process.exitValue(),
                            if (log.isFile) log.readText().ifBlank {
                                "(no diagnostics)"
                            } else "(no diagnostics)"
                        )
                    }
                } catch (e: Exception) {
                    Pair(-1, "Assembler error: ${e.message}")
                }

                runOnUiThread {
                    assemble.isEnabled = true
                    if (result.first == 0 && output.isFile && output.length() > 0) {
                        pendingAssemblyObjectFile = output
                        assemblyResultView.text =
                            "ASSEMBLY SUCCESS\nAArch64 ELF object: ${output.length()} bytes\nChoose SAVE .O to export."
                    } else {
                        pendingAssemblyObjectFile = null
                        assemblyResultView.text =
                            "ASSEMBLY FAILED (exit ${result.first})\n${result.second}"
                    }
                }
            }
        }

        val saveObject = makeCompactButton("SAVE .O", green)
        saveObject.setOnClickListener {
            val compiled = pendingAssemblyObjectFile
            if (compiled == null || !compiled.isFile) {
                assemblyResultView.text = "Compile assembly first."
            } else {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, "output.o")
                }
                startActivityForResult(intent, assemblyCompileSaveFile)
            }
        }

        val back = makeCompactButton("MAIN MENU", orange)
        back.setOnClickListener { showHome() }

        for (button in listOf(open, saveAs, assemble, saveObject, back)) {
            actions.addView(
                button,
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            )
        }

        assemblyCodeEditor = EditText(this).apply {
            setText("// LLVM Studio - AArch64 assembly\n.text\n.global _start\n_start:\n    // Write AArch64 instructions here\n")
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setTextColor(Color.rgb(220, 230, 245))
            setHint("Write AArch64 assembly source...")
            setPadding(10, 10, 10, 10)
            setBackgroundColor(Color.rgb(8, 13, 25))
            isSingleLine = false
            setHorizontallyScrolling(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(assemblyCodeEditor)
        }

        assemblyResultView = TextView(this).apply {
            text = "AArch64 assembler ready."
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.LTGRAY)
            setPadding(8, 8, 8, 8)
            background = shape(panel, 6)
        }

        root.addView(heading, matchWrap())
        root.addView(actions, matchWrap())
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        root.addView(
            assemblyResultView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 75
            )
        )
        setContentView(root)
    }

    private fun showLuaEditor() {
        isAssemblyEditorVisible = false
        isInspectorVisible = false
        isLuaEditorVisible = true

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(10, 10, 10, 10)
            setBackgroundColor(bg)
        }

        val heading = TextView(this).apply {
            text = "⚡ LLVM Studio  /  Lua 5.3.6"
            textSize = 19f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(90, 175, 255))
            setPadding(4, 8, 4, 10)
        }

        luaCodeEditor = EditText(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            gravity = Gravity.TOP or Gravity.START
            setTextColor(Color.rgb(205, 225, 245))
            setHintTextColor(Color.GRAY)
            hint = "-- Write Lua 5.3.6 code here"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(10, 10, 10, 10)
            background = shape(panel, 8)
            minLines = 10
        }

        luaResultView = TextView(this).apply {
            text = "Lua 5.3.6 ready. Open or write a .lua file."
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.LTGRAY)
            setPadding(10, 10, 10, 10)
            background = shape(panel, 8)
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        fun actionButton(label: String, color: Int, click: () -> Unit) {
            val button = makeCompactButton(label, color)
            button.setOnClickListener { click() }
            actions.addView(
                button,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply { setMargins(2, 3, 2, 3) }
            )
        }

        actionButton("OPEN", blue) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, luaOpenFile)
        }

        actionButton("SAVE", green) {
            pendingLuaText = luaCodeEditor.text.toString()
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "untitled.lua")
            }
            startActivityForResult(intent, luaSaveFile)
        }

        actionButton("COMPILE", purple) {
            val sourceText = luaCodeEditor.text.toString()
            val workDir = File(cacheDir, "lua-work").apply { mkdirs() }
            val source = File(workDir, "source.lua")
            val compiled = File(workDir, "output.luac")

            try {
                source.writeText(sourceText, Charsets.UTF_8)
                compiled.delete()
                luaResultView.text = "Compiling with Lua 5.3.6..."
            } catch (e: Exception) {
                luaResultView.text = "Source error: ${e.message}"
                return@actionButton
            }

            thread {
                val result = runLuaTool(
                    listOf(
                        File(applicationInfo.nativeLibraryDir, "libluac.so").absolutePath,
                        "-o", compiled.absolutePath,
                        source.absolutePath
                    ),
                    workDir
                )

                runOnUiThread {
                    if (result.first == 0 && compiled.isFile) {
                        pendingLuaOutputFile = compiled
                        luaResultView.text =
                            "Compile successful. Choose where to save output.luac."

                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/octet-stream"
                            putExtra(Intent.EXTRA_TITLE, "untitled.luac")
                        }
                        startActivityForResult(intent, luaCompileSaveFile)
                    } else {
                        luaResultView.text =
                            "COMPILE ERROR (exit ${result.first})\n${result.second}"
                    }
                }
            }
        }

        actionButton("RUN", cyan) {
            val workDir = File(cacheDir, "lua-work").apply { mkdirs() }
            val source = File(workDir, "source.lua")

            try {
                source.writeText(luaCodeEditor.text.toString(), Charsets.UTF_8)
                luaResultView.text = "Running Lua script..."
            } catch (e: Exception) {
                luaResultView.text = "Source error: ${e.message}"
                return@actionButton
            }

            thread {
                val result = runLuaTool(
                    listOf(
                        File(applicationInfo.nativeLibraryDir, "liblua-cli.so").absolutePath,
                        source.absolutePath
                    ),
                    workDir
                )

                runOnUiThread {
                    luaResultView.text =
                        "RUN RESULT (exit ${result.first})\n${result.second}"
                }
            }
        }

        val back = makeCompactButton("← MAIN MENU", orange)
        back.setOnClickListener { showHome() }

        root.addView(heading, matchWrap())
        root.addView(actions, matchWrap())
        root.addView(
            luaCodeEditor,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { setMargins(0, 5, 0, 5) }
        )
        root.addView(
            TextView(this).apply {
                text = "OUTPUT / ERRORS"
                textSize = 11f
                setTextColor(Color.rgb(90, 175, 255))
            },
            matchWrap()
        )

        val resultScroll = ScrollView(this)
        resultScroll.addView(luaResultView)
        root.addView(
            resultScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                105
            )
        )
        root.addView(back, matchWrap())
        setContentView(root)
    }

    private fun runLuaTool(
        command: List<String>,
        workDir: File
    ): Pair<Int, String> {
        return try {
            val outputFile = File(workDir, "lua-tool-output.txt")
            val process = ProcessBuilder(command)
                .directory(workDir)
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .apply {
                    environment()["LD_LIBRARY_PATH"] =
                        applicationInfo.nativeLibraryDir
                    environment()["HOME"] = filesDir.absolutePath
                }
                .start()

            val finished = process.waitFor(
                60,
                java.util.concurrent.TimeUnit.SECONDS
            )

            if (!finished) {
                process.destroyForcibly()
                process.waitFor()
                val output = if (outputFile.isFile) {
                    outputFile.readText()
                } else {
                    ""
                }
                Pair(124, "Lua process timed out after 60 seconds.\n$output")
            } else {
                val output = if (outputFile.isFile) {
                    outputFile.readText()
                } else {
                    ""
                }
                Pair(process.exitValue(), output.ifBlank { "(no output)" })
            }
        } catch (e: Exception) {
            Pair(-1, "Lua process error: ${e.message}")
        }
    }

    private fun showFeature(name: String) {
        if (name == "Lua Compiler") {
            showLuaEditor()
            return
        }
        if (name == "Assembly Editor") {
            showAssemblyEditor()
            return
        }
        isInspectorVisible = false
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 18, 16, 16)
            setBackgroundColor(bg)
        }

        val title = TextView(this).apply {
            text = "⚡ LLVM Studio"
            textSize = 25f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(90, 175, 255))
        }

        val heading = TextView(this).apply {
            text = name
            textSize = 22f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(8, 28, 8, 20)
        }

        val info = TextView(this).apply {
            text = "This feature is planned for LLVM Studio.\\n\\n" +
                "It is not implemented yet."
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(12, 20, 12, 30)
            background = shape(panel, 14)
        }

        val back = makeButton("← MAIN MENU", blue)
        back.setOnClickListener { showHome() }

        val inspector = makeButton("📂 OPEN FILE INSPECTOR", green)
        inspector.setOnClickListener { showInspector() }

        root.addView(title, matchWrap())
        root.addView(heading, matchWrap())
        root.addView(info, matchWrap())
        addGap(root, 18)
        root.addView(back, matchWrap())
        addGap(root, 10)
        root.addView(inspector, matchWrap())

        setContentView(root)
    }

    private fun showInspector(
        initialMode: Int = -1,
        autoPick: Boolean = true
    ) {
        isLuaEditorVisible = false
        isAssemblyEditorVisible = false
        isInspectorVisible = true
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
            setBackgroundColor(bg)
        }

        val landscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        val workspace = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }

        val mainPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(1, 1, 1, 1)
        }

        val title = TextView(this).apply {
            text = "⚡ LLVM Studio"
            textSize = 18f
            setTextColor(Color.rgb(90, 175, 255))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(6, 6, 6, 10)
        }

        pathLabel = TextView(this).apply {
            text = "📂  No ELF / SO / object file selected"
            textSize = 12f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            setPadding(8, 7, 8, 7)
            background = shape(panel, 14)
        }

        val choose = makeCompactButton("📁  Choose ELF / .SO / .O", blue)
        choose.setOnClickListener {
            val i = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivityForResult(
                Intent.createChooser(i, "Select ELF / SO / Object File"),
                pickFile
            )
        }

        saveHexButton = makeCompactButton("💾  SAVE EDITED HEX AS NEW FILE", pink).apply {
            isEnabled = false
            alpha = 0.55f
            setOnClickListener { showHexEditorDialog() }
        }

        val outputLabel = TextView(this).apply {
            text = "📟  INSPECTION OUTPUT"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(255, 190, 90))
            setPadding(4, 10, 4, 5)
        }

        output = EditText(this).apply {
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
            textSize = 12f
            gravity = Gravity.TOP
            setTextColor(Color.rgb(190, 225, 255))
            setHintTextColor(Color.GRAY)
            hint = "Inspection output appears here..."
            minLines = 8
            setPadding(7, 5, 7, 5)
            background = shape(panel, 12)
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(output)
        }

        val toolsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(2, 2, 2, 2)
            background = shape(panel, 6)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        title.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        headerRow.addView(
            title,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val moreButton = makeCompactButton("⋮", purple).apply {
            textSize = 26f
            setPadding(8, 0, 8, 0)
            setOnClickListener { anchor ->
                val popup = PopupMenu(this@MainActivity, anchor)
                val operations = listOf(
                    "⚙️ Full Disassembly (AArch64)",
                    "📋 Show ELF Headers",
                    "🧩 Show Sections",
                    "🔎 Static Symbols",
                    "🌐 Dynamic Symbols",
                    "🧬 Functions / Disassembly",
                    "🔢 HEX Preview",
                    "🔤 String Analyzer",
                    "📦 Program Headers / Segments"
                )

                operations.forEachIndexed { index, name ->
                    popup.menu.add(0, index, index, name)
                }

                popup.menu.add(0, 100, 100, "← Main Menu")
                  popup.setOnMenuItemClickListener { item ->
                    val mode = item.itemId
                    if (mode == 100) {
                        showHome()
                        return@setOnMenuItemClickListener true
                    }
                    if (mode == 7) {
                        showStringAnalyzerDialog()
                    } else {
                        runInspection(mode)
                    }
                    true
                }
                popup.show()
            }
        }
        val openQuick = makeCompactButton("OPEN", blue).apply {
            setOnClickListener { choose.performClick() }
        }
        val findQuick = makeCompactButton("FIND", purple).apply {
            setOnClickListener {
                toolsPanel.visibility = View.VISIBLE
                searchInput.requestFocus()
                val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(searchInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }
        val bookmarkQuick = makeCompactButton("★", green).apply {
            setOnClickListener { saveOutputBookmark() }
        }

        for (quick in listOf(openQuick, findQuick, bookmarkQuick)) {
            headerRow.addView(
                quick,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(2, 0, 2, 0) }
            )
        }
        headerRow.addView(moreButton)
        mainPane.addView(headerRow, matchWrap())

        // Compact workspace tabs: connected to real inspection operations.
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 2, 0, 3)
        }

        val disassemblyTab = makeCompactButton("‹› Disassembly", blue).apply {
            setOnClickListener { runInspection(0) }
        }
        val hexTab = makeCompactButton("HEX View", purple).apply {
            setOnClickListener { runInspection(6) }
        }
        val stringTab = makeCompactButton("String View", cyan).apply {
            setOnClickListener { showStringAnalyzerDialog() }
        }
        val elfTab = makeCompactButton("ELF Info", green).apply {
            setOnClickListener { runInspection(1) }
        }

        for (tab in listOf(disassemblyTab, hexTab, stringTab, elfTab)) {
            tabRow.addView(
                tab,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(2, 0, 2, 0)
                }
            )
        }
        mainPane.addView(tabRow, matchWrap())


        mainPane.addView(pathLabel, matchWrap())
        addGap(mainPane, 2)
        mainPane.addView(choose, matchWrap())

        progressText = TextView(this).apply {
            text = "Ready"
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(4, 6, 4, 4)
        }

        progressBar = ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            progress = 0
            isIndeterminate = false
        }

        cancelInspectionButton = makeCompactButton("CANCEL INSPECTION", pink).apply {
            isEnabled = false
            alpha = 0.5f
            setOnClickListener {
                inspectionCancelled = true
                activeProcess?.destroy()
                progressText.text = "Cancellation requested..."
                isEnabled = false
                alpha = 0.5f
            }
        }

        mainPane.addView(progressText, matchWrap())
        mainPane.addView(progressBar, matchWrap())
        mainPane.addView(cancelInspectionButton, matchWrap())

        addGap(mainPane, 2)
        mainPane.addView(saveHexButton, matchWrap())
        mainPane.addView(outputLabel)

        pageInfo = TextView(this).apply {
            text = "Output pages will appear here"
            textSize = 12f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(4, 6, 4, 6)
        }

        val pageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        previousPageButton = makeCompactButton("← PREVIOUS", cyan).apply {
            isEnabled = false
            alpha = 0.5f
            setOnClickListener {
                if (outputPageHistory.isNotEmpty()) {
                    val previous = outputPageHistory.removeAt(
                        outputPageHistory.lastIndex
                    )
                    showOutputPage(previous)
                }
            }
        }

        nextPageButton = makeCompactButton("NEXT →", blue).apply {
            isEnabled = false
            alpha = 0.5f
            setOnClickListener {
                val file = inspectionOutputFile ?: return@setOnClickListener
                if (outputPageEnd < file.length()) {
                    outputPageHistory.add(outputPageStart)
                    showOutputPage(outputPageEnd)
                }
            }
        }

        pageRow.addView(
            previousPageButton,
            LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        )

        pageRow.addView(
            nextPageButton,
            LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        )

        toolsPanel.addView(pageInfo, matchWrap())
        toolsPanel.addView(pageRow, matchWrap())

        searchInput = EditText(this).apply {
            hint = "Search function / symbol / instruction"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
            background = shape(panel, 8)
            setPadding(10, 8, 10, 8)
        }
        toolsPanel.addView(searchInput, matchWrap())

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val searchButton = makeCompactButton("SEARCH", purple).apply {
            setOnClickListener { searchOutput() }
        }
        val previousMatchButton = makeCompactButton("← MATCH", cyan).apply {
            setOnClickListener { moveSearch(-1) }
        }
        val nextMatchButton = makeCompactButton("MATCH →", blue).apply {
            setOnClickListener { moveSearch(1) }
        }

        for (button in listOf(
            searchButton, previousMatchButton, nextMatchButton
        )) {
            searchRow.addView(
                button,
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            )
        }
        toolsPanel.addView(searchRow, matchWrap())

        jumpInput = EditText(this).apply {
            hint = "Output byte offset (decimal or 0xHEX)"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
            background = shape(panel, 8)
            setPadding(10, 8, 10, 8)
        }
        toolsPanel.addView(jumpInput, matchWrap())

        val navigationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val jumpButton = makeCompactButton("GO TO OFFSET", orange).apply {
            setOnClickListener {
                val raw = jumpInput.text.toString().trim()
                val offset = if (raw.startsWith("0x", true)) {
                    raw.substring(2).toLongOrNull(16)
                } else {
                    raw.toLongOrNull()
                }

                if (offset == null || offset < 0L) {
                    searchStatus.text = "Enter a valid non-negative offset."
                } else {
                    navigateToOutputOffset(offset)
                }
            }
        }

        val bookmarkButton = makeCompactButton("SAVE BOOKMARK", green).apply {
            setOnClickListener { saveOutputBookmark() }
        }

        val openBookmarkButton = makeCompactButton("OPEN LAST", pink).apply {
            setOnClickListener { openLastOutputBookmark() }
        }

        for (button in listOf(
            jumpButton, bookmarkButton, openBookmarkButton
        )) {
            navigationRow.addView(
                button,
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            )
        }
        toolsPanel.addView(navigationRow, matchWrap())

        searchStatus = TextView(this).apply {
            text = "Search ready. Bookmarks are kept for this session."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(4, 5, 4, 5)
        }
        toolsPanel.addView(searchStatus, matchWrap())

        val toolsToggle = makeCompactButton("TOOLS ▾  Search • Jump • Pages • Bookmarks", orange).apply {
            setOnClickListener {
                val opening = toolsPanel.visibility != View.VISIBLE
                toolsPanel.visibility = if (opening) View.VISIBLE else View.GONE
                text = if (opening) "TOOLS ▴  Hide tools" else "TOOLS ▾  Search • Jump • Pages • Bookmarks"
            }
        }
        mainPane.addView(toolsToggle, matchWrap())
        mainPane.addView(toolsPanel, matchWrap())

        mainPane.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        if (landscape) {
            workspace.addView(
                mainPane,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.90f)
            )

            val sidePanel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(3, 3, 3, 3)
            }

            fun addInfoPanel(label: String, detail: String, accent: Int) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(1, 2, 1, 2)
                    background = shape(panel, 6)
                }

                val heading = TextView(this).apply {
                    text = label
                    textSize = 9f
                    gravity = Gravity.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(accent)
                    setSingleLine(true)
                }

                val body = TextView(this).apply {
                    text = detail
                    textSize = 8f
                    gravity = Gravity.CENTER
                    setTextColor(Color.LTGRAY)
                    setSingleLine(true)
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }

                card.addView(heading, matchWrap())
                card.addView(body, matchWrap())

                val params = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                ).apply {
                    setMargins(1, 2, 1, 2)
                }
                sidePanel.addView(card, params)
            }

            addInfoPanel("REG", "No data", cyan)
            addInfoPanel("STK", "No data", purple)
            addInfoPanel("BP", "No data", pink)

            workspace.addView(
                sidePanel,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.10f)
            )
        } else {
            workspace.addView(
                mainPane,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        root.addView(
            workspace,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        val workspaceStatus = TextView(this).apply {
            text = "● READY   •   LLVM 21.1.8   •   AARCH64   •   64-BIT   •   SYSTEM ROTATION"
            textSize = 10f
            setTextColor(Color.rgb(100, 220, 170))
            setPadding(6, 3, 6, 3)
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = shape(panel, 4)
        }
        root.addView(workspaceStatus, matchWrap())

        setContentView(root)

        if (initialMode >= 0) {
            pendingInspectionMode = initialMode
            if (selectedFile != null) {
                pendingInspectionMode = null
                if (initialMode == 7) {
                    showStringAnalyzerDialog()
                } else {
                    runInspection(initialMode)
                }
            } else if (autoPick) {
                choose.performClick()
            }
        } else if (autoPick) {
            choose.performClick()
        }
    }

    private fun showStringAnalyzerDialog() {
        val lengthInput = EditText(this).apply {
            hint = "Minimum string length"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText("4")
        }

        android.app.AlertDialog.Builder(this)
            .setTitle("String Analyzer")
            .setMessage("Enter minimum string length (1-256)")
            .setView(lengthInput)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SCAN") { _, _ ->
                stringMinLengthInput = lengthInput
                runInspection(7)
            }
            .show()
    }

    private fun shape(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    private fun makeCompactButton(label: String, color: Int): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = shape(color, 8)
            backgroundTintList = ColorStateList.valueOf(color)
            setPadding(5, 3, 5, 3)
            minHeight = 34
            minimumHeight = 34
        }
    }

    private fun makeButton(label: String, color: Int): Button {
        return Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = shape(color, 18)
            backgroundTintList = ColorStateList.valueOf(color)
            setPadding(12, 12, 12, 12)
            minHeight = 54
        }
    }

    private fun matchWrap(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun addGap(root: LinearLayout, height: Int) {
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, height))
    }

    private fun getDisplayName(uri: Uri): String {
        var name: String? = null

        try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(
                        OpenableColumns.DISPLAY_NAME
                    )
                    if (index >= 0) name = cursor.getString(index)
                }
            }
        } catch (_: Exception) {
        }

        return name?.takeIf { it.isNotBlank() }
            ?: Uri.decode(uri.lastPathSegment ?: "Selected file")
                .substringAfterLast('/')
                .substringAfterLast(':')
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)


        if (requestCode == luaOpenFile) {
            if (resultCode != RESULT_OK) return
            val uri = data?.data ?: return
            try {
                val source = contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Cannot open Lua source" }
                    input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                showLuaEditor()
                luaCodeEditor.setText(source)
                luaResultView.text = "Lua source opened."
            } catch (e: Exception) {
                Toast.makeText(
                    this, "Lua open error: ${e.message}", Toast.LENGTH_LONG
                ).show()
            }
            return
        }

        if (requestCode == luaSaveFile) {
            try {
                if (resultCode != RESULT_OK) return
                val destination = data?.data ?: return
                val source = requireNotNull(pendingLuaText) {
                    "Lua source text missing"
                }
                contentResolver.openOutputStream(destination, "wt").use { stream ->
                    requireNotNull(stream) { "Cannot create Lua file" }
                    stream.write(source.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                Toast.makeText(this, "Lua source saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this, "Lua save error: ${e.message}", Toast.LENGTH_LONG
                ).show()
            } finally {
                pendingLuaText = null
            }
            return
        }

        if (requestCode == luaCompileSaveFile) {
            try {
                if (resultCode != RESULT_OK) return
                val destination = data?.data ?: return
                val compiled = requireNotNull(pendingLuaOutputFile) {
                    "Compiled Lua bytecode missing"
                }
                contentResolver.openOutputStream(destination, "wt").use { stream ->
                    requireNotNull(stream) { "Cannot create bytecode file" }
                    compiled.inputStream().use { it.copyTo(stream) }
                    stream.flush()
                }
                Toast.makeText(this, "Lua bytecode saved", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this, "Bytecode save error: ${e.message}", Toast.LENGTH_LONG
                ).show()
            } finally {
                pendingLuaOutputFile = null
            }
            return
        }

        if (requestCode == assemblyCompileSaveFile) {
            if (resultCode != RESULT_OK) return
            val destination = data?.data ?: return
            try {
                val compiled = requireNotNull(pendingAssemblyObjectFile) {
                    "Compiled object file missing"
                }
                contentResolver.openOutputStream(destination, "wt").use { stream ->
                    requireNotNull(stream) { "Cannot create object file" }
                    compiled.inputStream().use { it.copyTo(stream) }
                    stream.flush()
                }
                Toast.makeText(
                    this, "AArch64 object saved", Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this, "Object save error: ${e.message}", Toast.LENGTH_LONG
                ).show()
            } finally {
                pendingAssemblyObjectFile = null
            }
            return
        }

        if (requestCode == assemblyOpenFile) {
            if (resultCode != RESULT_OK) return
            val uri = data?.data ?: return
            try {
                val source = contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Cannot open assembly source" }
                    input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                showAssemblyEditor()
                assemblyCodeEditor.setText(source)
                Toast.makeText(this, "Assembly source opened",
                    Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Open error: ${e.message}",
                    Toast.LENGTH_LONG).show()
            }
            return
        }

        if (requestCode == assemblySaveFile) {
            try {
                if (resultCode != RESULT_OK) return
                val destination = data?.data ?: return
                val source = requireNotNull(pendingAssemblyText) {
                    "Assembly text missing"
                }
                contentResolver.openOutputStream(destination, "wt").use { output ->
                    requireNotNull(output) { "Cannot create destination file" }
                    output.write(source.toByteArray(Charsets.UTF_8))
                    output.flush()
                }
                Toast.makeText(this, "Assembly saved as a new file",
                    Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Save error: ${e.message}",
                    Toast.LENGTH_LONG).show()
            } finally {
                pendingAssemblyText = null
            }
            return
        }


        if (requestCode == pickFile) {
            if (resultCode != RESULT_OK) {
                pendingInspectionMode = null
                Toast.makeText(this, "File selection cancelled (code: $resultCode)", Toast.LENGTH_LONG).show()
                return
            }

            val uri = data?.data
            if (uri == null) {
                pendingInspectionMode = null
                Toast.makeText(this, "Picker returned no file URI", Toast.LENGTH_LONG).show()
                return
            }

            selectedFile = uri
            searchGeneration++
            searchMatches.clear()
            searchIndex = -1
            outputBookmarks.clear()
            outputPageHistory.clear()
            inspectionOutputFile = null
            outputPageStart = 0L
            outputPageEnd = 0L
            previewByteCount = 0
            hexOriginalPrefixSize = 0
            saveHexButton.isEnabled = false
            saveHexButton.alpha = 0.55f
            pathLabel.text = "📂  " + getDisplayName(uri)
            output.setText("File selected successfully.\\nChoose an operation from the ⋮ menu.")
            Toast.makeText(this, "File selected successfully", Toast.LENGTH_SHORT).show()

            val pendingMode = pendingInspectionMode
            pendingInspectionMode = null
            if (pendingMode != null) {
                if (pendingMode == 7) {
                    showStringAnalyzerDialog()
                } else {
                    runInspection(pendingMode)
                }
            }
            return
        }

        if (requestCode == saveFile) {
            try {
                if (resultCode != RESULT_OK) return

                val destination = data?.data ?: return
                val source = requireNotNull(pendingHexSource) {
                    "Original file reference missing"
                }
                val editedPrefix = requireNotNull(pendingHexBytes) {
                    "Edited HEX data missing"
                }
                val originalPrefixSize = pendingHexOriginalPrefixSize
                require(originalPrefixSize > 0) {
                    "Original HEX preview length missing"
                }

                contentResolver.openInputStream(source).use { input ->
                    requireNotNull(input) { "Cannot read original file" }
                    val originalPrefix = readAtMost(input, originalPrefixSize)
                    require(originalPrefix.size == originalPrefixSize) {
                        "Original file changed or is too short"
                    }

                    contentResolver.openOutputStream(destination, "wt").use { output ->
                        requireNotNull(output) { "Cannot open destination" }
                        output.write(editedPrefix)
                        input.copyTo(output)
                        output.flush()
                    }
                }

                Toast.makeText(
                    this, "Full file saved as a new copy",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this, "Save error: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                pendingHexBytes = null
                pendingHexSource = null
                pendingHexOriginalPrefixSize = 0
            }
            return
        }

        if (resultCode != RESULT_OK) return
    }

    private fun showHexEditorDialog() {
        if (previewByteCount <= 0 || selectedFile == null) {
            Toast.makeText(this, "Run HEX Preview first", Toast.LENGTH_SHORT).show()
            return
        }

        val initial = output.text.toString()
        val bytes = mutableListOf<String>()

        for (line in initial.lines()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 2) continue
            if (!parts[0].matches(Regex("[0-9a-fA-F]{8}"))) continue
            for (part in parts.drop(1)) {
                if (part.matches(Regex("[0-9a-fA-F]{2}"))) {
                    bytes.add(part.lowercase())
                }
            }
        }

        if (bytes.size != previewByteCount) {
            Toast.makeText(this, "HEX preview is invalid. Run preview again.", Toast.LENGTH_LONG).show()
            return
        }

        val editor = EditText(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(Color.rgb(190, 225, 255))
            setHintTextColor(Color.GRAY)
            gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(bytes.chunked(16).mapIndexed { index, row ->
                "%08x  %s".format(index * 16, row.joinToString(" "))
            }.joinToString("\n"))
            minLines = 12
            setPadding(10, 10, 10, 10)
            background = shape(panel, 8)
        }

        val help = TextView(this).apply {
            text = "Edit byte pairs (00–FF). Add or remove pairs to insert/delete bytes. Keep 8-digit offsets at each line start; offsets are labels and are recalculated when saving."
            textSize = 11f
            setTextColor(Color.LTGRAY)
            setPadding(4, 4, 4, 8)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 8, 12, 4)
            addView(help)
            addView(editor, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
        }

        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("HEX Editor — first 4096 bytes")
            .setView(content)
            .setNegativeButton("CANCEL", null)
            .setNeutralButton("APPLY", null)
            .setPositiveButton("SAVE AS", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                try {
                    val parsed = parseHexEditorText(editor.text.toString())
                    require(parsed.isNotEmpty()) { "No HEX bytes found" }
                    output.setText(formatHexEditorBytes(parsed))
                    previewByteCount = parsed.size
                    Toast.makeText(this, "HEX changes applied to preview", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                } catch (e: Exception) {
                    editor.error = e.message ?: "Invalid HEX data"
                }
            }

            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val parsed = parseHexEditorText(editor.text.toString())
                    require(parsed.isNotEmpty()) { "No HEX bytes found" }

                    pendingHexBytes = parsed
                    pendingHexSource = selectedFile
                        ?: error("Original file is no longer selected")
                    pendingHexOriginalPrefixSize = hexOriginalPrefixSize

                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE, "edited-copy.bin")
                    }
                    startActivityForResult(intent, saveFile)
                    dialog.dismiss()
                } catch (e: Exception) {
                    editor.error = e.message ?: "Invalid HEX data"
                }
            }
        }
        dialog.show()
    }

    private fun parseHexEditorText(source: String): ByteArray {
        val result = mutableListOf<Byte>()
        for (line in source.lines()) {
            val trimmed = line.substringBefore("#").trim()
            if (trimmed.isEmpty()) continue

            val parts = trimmed.split(Regex("\\s+")).toMutableList()
            if (parts.firstOrNull()?.matches(Regex("[0-9a-fA-F]{8}")) == true) {
                parts.removeAt(0)
            }

            for (part in parts) {
                require(part.matches(Regex("[0-9a-fA-F]{2}"))) {
                    "Invalid byte: $part"
                }
                result.add(part.toInt(16).toByte())
            }
        }
        return result.toByteArray()
    }

    private fun formatHexEditorBytes(bytes: ByteArray): String {
        return buildString {
            for (offset in bytes.indices step 16) {
                val end = minOf(offset + 16, bytes.size)
                append("%08x  ".format(offset))
                append(bytes.sliceArray(offset until end).joinToString(" ") {
                    "%02x".format(it.toInt() and 0xff)
                })
                append("\n")
            }
            append("\nHEX preview: ${bytes.size} edited bytes.")
        }
    }

    private fun readAtMost(
        input: java.io.InputStream,
        limit: Int
    ): ByteArray {
        val buffer = ByteArray(limit)
        var count = 0

        while (count < limit) {
            val read = input.read(buffer, count, limit - count)
            if (read < 0) break
            if (read == 0) continue
            count += read
        }
        return buffer.copyOf(count)
    }


    private fun colorizeInspectionText(source: String): SpannableString {
        val styled = SpannableString(source)

        styled.setSpan(
            ForegroundColorSpan(Color.rgb(220, 230, 245)),
            0, source.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        fun paint(pattern: Regex, group: Int, color: Int, bold: Boolean = false) {
            for (match in pattern.findAll(source)) {
                val range = match.groups[group] ?: continue
                styled.setSpan(
                    ForegroundColorSpan(color),
                    range.range.first,
                    range.range.last + 1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                if (bold) {
                    styled.setSpan(
                        StyleSpan(Typeface.BOLD),
                        range.range.first,
                        range.range.last + 1,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
        }

        // AArch64 instruction addresses.
        paint(
            Regex("(?m)^\\s*([0-9a-fA-F]+:)"),
            1, Color.rgb(100, 220, 130), true
        )

        // AArch64 instruction bytes.
        paint(
            Regex("(?m)^\\s*[0-9a-fA-F]+:(\\s+(?:[0-9a-fA-F]{2,8}\\s+)+)"),
            1, Color.rgb(255, 205, 95)
        )

        // Assembly mnemonics.
        paint(
            Regex("(?m)^\\s*[0-9a-fA-F]+:\\s+(?:[0-9a-fA-F]{2,8}\\s+)+([A-Za-z.][A-Za-z0-9_.]*)"),
            1, Color.rgb(70, 215, 235), true
        )

        // Function and symbol labels.
        paint(
            Regex("(?m)^.*(<[^>]+>:)"),
            1, Color.rgb(190, 135, 255), true
        )

        // ELF section names and section table rows.
        paint(
            Regex("(?m)^\\s*(\\[\\s*\\d+\\]|Sections:|Idx\\s+Name)"),
            1, Color.rgb(255, 175, 100), true
        )

        return styled
    }

    private fun showOutputPage(start: Long) {
        val file = inspectionOutputFile ?: return

        try {
            val length = file.length()
            val safeStart = start.coerceIn(0L, length)
            val count = minOf(outputPageSize.toLong(), length - safeStart).toInt()
            val bytes = ByteArray(count)

            java.io.RandomAccessFile(file, "r").use { random ->
                random.seek(safeStart)
                random.readFully(bytes)
                outputPageEnd = random.filePointer
            }

            outputPageStart = safeStart
            output.setText(colorizeInspectionText(String(bytes, Charsets.UTF_8)))

            pageInfo.text =
                "Bytes $safeStart–$outputPageEnd / $length  |  Exit: $inspectionExitCode"

            previousPageButton.isEnabled = outputPageHistory.isNotEmpty()
            previousPageButton.alpha =
                if (previousPageButton.isEnabled) 1f else 0.5f

            nextPageButton.isEnabled = outputPageEnd < length
            nextPageButton.alpha =
                if (nextPageButton.isEnabled) 1f else 0.5f

        } catch (e: Exception) {
            output.setText("Cannot read output page: ${e.message}")
        }
    }

    private fun navigateToOutputOffset(offset: Long) {
        val file = inspectionOutputFile
        if (file == null) {
            searchStatus.text = "Run an inspection first."
            return
        }

        if (file.length() == 0L) {
            searchStatus.text = "Inspection output is empty."
            return
        }

        outputPageHistory.add(outputPageStart)
        showOutputPage(offset.coerceIn(0L, file.length() - 1L))
        searchStatus.text = "Opened output offset $offset"
    }

    private fun searchOutput() {
        val file = inspectionOutputFile
        val query = searchInput.text.toString().trim()

        if (file == null) {
            searchStatus.text = "Run an inspection first."
            return
        }
        if (query.isEmpty()) {
            searchStatus.text = "Enter text to search."
            return
        }

        val pattern = query.toByteArray(Charsets.UTF_8)
        if (pattern.size > 4096) {
            searchStatus.text = "Search text is too long."
            return
        }

        searchStatus.text = "Searching output file..."
        searchGeneration++
        val generation = searchGeneration
        searchMatches.clear()
        searchIndex = -1

        thread {
            val matches = mutableListOf<Long>()

            try {
                java.io.RandomAccessFile(file, "r").use { random ->
                    val chunkSize = 64 * 1024
                    val buffer = ByteArray(chunkSize + pattern.size)
                    var carry = 0
                    var fileOffset = 0L

                    val lowerPattern = pattern.map {
                        val v = it.toInt() and 255
                        if (v in 65..90) v + 32 else v
                    }

                    while (true) {
                        val count = random.read(buffer, carry, chunkSize)
                        if (count < 0) break

                        val available = carry + count
                        val baseOffset = fileOffset - carry
                        val lastStart = available - pattern.size

                        if (lastStart >= 0) {
                            for (i in 0..lastStart) {
                                var equal = true

                                for (j in pattern.indices) {
                                    val v = buffer[i + j].toInt() and 255
                                    val folded =
                                        if (v in 65..90) v + 32 else v

                                    if (folded != lowerPattern[j]) {
                                        equal = false
                                        break
                                    }
                                }

                                if (equal) {
                                    matches.add(baseOffset + i)
                                    if (matches.size >= 10000) break
                                }
                            }
                        }

                        if (matches.size >= 10000 || count == 0) break

                        fileOffset += count
                        carry = minOf(pattern.size - 1, available)

                        if (carry > 0) {
                            System.arraycopy(
                                buffer, available - carry,
                                buffer, 0, carry
                            )
                        }
                    }
                }

                runOnUiThread {
                    if (generation != searchGeneration) return@runOnUiThread
                    searchMatches.clear()
                    searchMatches.addAll(matches)
                    searchIndex = if (matches.isEmpty()) -1 else 0

                    if (matches.isEmpty()) {
                        searchStatus.text = "No matches found: $query"
                    } else {
                        searchStatus.text =
                            "Found ${matches.size} matches. Showing 1."
                        navigateToOutputOffset(matches[0])
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == searchGeneration) {
                        searchStatus.text = "Search error: ${e.message}"
                    }
                }
            }
        }
    }

    private fun moveSearch(direction: Int) {
        if (searchMatches.isEmpty()) {
            searchStatus.text = "Run Search first."
            return
        }

        searchIndex =
            (searchIndex + direction + searchMatches.size) %
            searchMatches.size

        val offset = searchMatches[searchIndex]
        searchStatus.text =
            "Match ${searchIndex + 1} of ${searchMatches.size}"
        navigateToOutputOffset(offset)
    }

    private fun saveOutputBookmark() {
        if (inspectionOutputFile == null) {
            searchStatus.text = "Run an inspection first."
            return
        }

        val name = "Bookmark ${outputBookmarks.size + 1}"
        outputBookmarks.add(name to outputPageStart)
        searchStatus.text =
            "$name saved at output offset $outputPageStart"
    }

    private fun openLastOutputBookmark() {
        val bookmark = outputBookmarks.lastOrNull()
        if (bookmark == null) {
            searchStatus.text = "No bookmarks saved in this session."
            return
        }

        searchStatus.text = "Opening ${bookmark.first}"
        navigateToOutputOffset(bookmark.second)
    }


    // Disk-backed, bounded-memory ASCII and UTF-8 string scanner.
    private fun scanStrings(source: File, minimumLength: Int): File {
        val result = File(cacheDir, "strings-${System.currentTimeMillis()}.txt")
        val buffer = ByteArray(64 * 1024)
        val candidate = ByteArray(4096)

        var candidateSize = 0
        var candidateStart = -1L
        var fileOffset = 0L
        var overflow = false
        var stringCount = 0L
        var lastProgress = 0L

        fun flushCandidate(writer: java.io.BufferedWriter) {
            val wasOverflow = overflow
            overflow = false

            if (candidateSize == 0) {
                candidateStart = -1L
                return
            }

            var decoded: String? = null
            var validByteCount = candidateSize

            // Remove up to three incomplete trailing UTF-8 bytes.
            while (validByteCount > 0 && validByteCount >= candidateSize - 3 && decoded == null) {
                try {
                    val decoder = Charsets.UTF_8.newDecoder()
                        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)

                    decoded = decoder.decode(
                        java.nio.ByteBuffer.wrap(candidate, 0, validByteCount)
                    ).toString()
                } catch (_: java.nio.charset.CharacterCodingException) {
                    validByteCount--
                }
            }

            if (decoded != null) {
                val valid = decoded.codePoints().allMatch { cp ->
                    !Character.isISOControl(cp) &&
                    Character.getType(cp) != Character.FORMAT.toInt() &&
                    Character.getType(cp) != Character.LINE_SEPARATOR.toInt() &&
                    Character.getType(cp) != Character.PARAGRAPH_SEPARATOR.toInt()
                }

                if (valid && decoded.codePointCount(0, decoded.length) >= minimumLength) {
                    writer.write("0x%016X".format(java.util.Locale.US, candidateStart))
                    writer.write("\t")
                    writer.write(decoded)
                    if (wasOverflow) writer.write(" [TRUNCATED]")
                    writer.newLine()
                    stringCount++
                }
            }

            candidateSize = 0
            candidateStart = -1L
        }

        try {
            java.io.BufferedInputStream(
                java.io.FileInputStream(source),
                64 * 1024
            ).use { input ->
                java.io.BufferedWriter(
                    java.io.OutputStreamWriter(
                        java.io.FileOutputStream(result),
                        Charsets.UTF_8
                    ),
                    64 * 1024
                ).use { writer ->

                    writer.write("LLVM Studio - String Analyzer")
                    writer.newLine()
                    writer.write("Source: ${source.name}")
                    writer.newLine()
                    writer.write("Minimum length: $minimumLength")
                    writer.newLine()
                    writer.write("Format: file offset<TAB>string")
                    writer.newLine()
                    writer.newLine()

                    while (true) {
                        if (inspectionCancelled) {
                            error("Inspection cancelled")
                        }

                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue

                        for (i in 0 until read) {
                            val value = buffer[i].toInt() and 0xff
                            val printable = value in 0x20..0x7e || value >= 0x80

                            if (printable) {
                                if (!overflow) {
                                    if (candidateSize == 0) {
                                        candidateStart = fileOffset
                                    }

                                    if (candidateSize < candidate.size) {
                                        candidate[candidateSize++] = value.toByte()
                                    } else {
                                        // Keep the first 4096 bytes; consume the rest.
                                        overflow = true
                                    }
                                }
                            } else {
                                flushCandidate(writer)
                            }

                            fileOffset++
                        }

                        if (fileOffset - lastProgress >= 4L * 1024 * 1024) {
                            lastProgress = fileOffset
                            val total = source.length()
                            val percent = if (total > 0L) {
                                ((fileOffset * 100L) / total).coerceIn(0L, 100L).toInt()
                            } else {
                                0
                            }

                            runOnUiThread {
                                if (!inspectionCancelled) {
                                    progressBar.isIndeterminate = false
                                    progressBar.progress = percent
                                    progressText.text =
                                        "Scanning: $percent% | $stringCount strings"
                                }
                            }
                        }
                    }

                    flushCandidate(writer)
                    writer.flush()
                }
            }

            if (inspectionCancelled) {
                error("Inspection cancelled")
            }

            runOnUiThread {
                progressBar.isIndeterminate = false
                progressBar.progress = 100
                progressText.text = "String scan complete: $stringCount strings"
            }

            return result
        } catch (e: Exception) {
            result.delete()
            throw e
        }
    }

    private fun runInspection(mode: Int) {
        val uri = selectedFile ?: run {
            output.setText("Select a file first.")
            return
        }

        if (inspectionRunning) {
            searchStatus.text = "An inspection is already running."
            return
        }

        inspectionRunning = true
        inspectionCancelled = false
        activeProcess = null

        searchMatches.clear()
        searchIndex = -1
        outputBookmarks.clear()
        outputPageHistory.clear()
        inspectionOutputFile = null
        outputPageStart = 0L
        outputPageEnd = 0L
        searchGeneration++
        searchStatus.text = "Search and bookmarks reset."

        saveHexButton.isEnabled = false
        saveHexButton.alpha = 0.55f
        cancelInspectionButton.isEnabled = true
        cancelInspectionButton.alpha = 1f
        progressBar.isIndeterminate = false
        progressBar.progress = 0
        progressText.text = "Preparing file..."

        output.setText("Preparing inspection...\n")

        thread {
            try {
                var totalBytes = -1L

                contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val sizeIndex =
                            cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                            totalBytes = cursor.getLong(sizeIndex)
                        }
                    }
                }

                if (inspectionCancelled) {
                    error("Inspection cancelled")
                }

                val local = File(cacheDir, "input.bin")
                var copiedBytes = 0L
                var lastUpdate = 0L

                val input = contentResolver.openInputStream(uri)
                    ?: error("Cannot open selected file")

                input.use { src ->
                    local.outputStream().buffered(64 * 1024).use { dst ->
                        val buffer = ByteArray(64 * 1024)

                        while (true) {
                            if (inspectionCancelled) {
                                error("Inspection cancelled")
                            }

                            val count = src.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue

                            dst.write(buffer, 0, count)
                            copiedBytes += count

                            if (
                                copiedBytes - lastUpdate >= 1024 * 1024 ||
                                (totalBytes > 0 && copiedBytes >= totalBytes)
                            ) {
                                lastUpdate = copiedBytes

                                runOnUiThread {
                                    if (!inspectionCancelled) {
                                        if (totalBytes > 0) {
                                            val percent =
                                                ((copiedBytes * 100) /
                                                    totalBytes)
                                                    .coerceIn(0L, 100L)
                                                    .toInt()

                                            progressBar.progress = percent
                                            progressText.text =
                                                "Copying: $percent% " +
                                                "($copiedBytes / $totalBytes bytes)"
                                        } else {
                                            progressBar.isIndeterminate = true
                                            progressText.text =
                                                "Copying: $copiedBytes bytes"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (inspectionCancelled) {
                    error("Inspection cancelled")
                }

                if (mode == 6) {
                    val bytes = local.inputStream().use {
                        readAtMost(it, 4096)
                    }

                    val text = buildString {
                        for (offset in bytes.indices step 16) {
                            val slice = bytes.sliceArray(
                                offset until minOf(offset + 16, bytes.size)
                            )
                            append("%08x  ".format(offset))
                            append(slice.joinToString(" ") {
                                "%02x".format(it)
                            })
                            append("\n")
                        }
                        append("\nHEX preview only (first 4096 bytes).")
                    }

                    runOnUiThread {
                        output.setText(text)
                        previewByteCount = bytes.size
                        hexOriginalPrefixSize = bytes.size
                        saveHexButton.isEnabled = bytes.isNotEmpty()
                        saveHexButton.alpha =
                            if (bytes.isNotEmpty()) 1f else 0.55f
                        progressBar.isIndeterminate = false
                        progressBar.progress = 100
                        progressText.text = "HEX preview ready"
                    }
                    return@thread
                }

                if (mode == 7) {
                    val minimumLength = stringMinLengthInput.text.toString()
                        .toIntOrNull()
                        ?.coerceIn(1, 256) ?: 4

                    val resultFile = scanStrings(local, minimumLength)

                    runOnUiThread {
                        inspectionOutputFile = resultFile
                        inspectionExitCode = 0
                        outputPageHistory.clear()
                        showOutputPage(0L)
                        saveHexButton.isEnabled = false
                        saveHexButton.alpha = 0.55f
                        progressBar.isIndeterminate = false
                        progressBar.progress = 100
                        progressText.text = "String Analyzer completed"
                    }
                    return@thread
                }

                runOnUiThread {
                    progressBar.isIndeterminate = true
                    progressText.text = "Running LLVM inspection..."
                }

                val tool = File(
                    applicationInfo.nativeLibraryDir,
                    "libllvm-objdump.so"
                )

                if (!tool.exists()) {
                    error("Bundled ARM64 llvm-objdump not found")
                }
                if (!tool.canExecute()) {
                    error("llvm-objdump is not executable")
                }

                val args = when (mode) {
                    0 -> listOf(
                        "-D",
                        "--show-all-symbols",
                        "--demangle",
                        "--arch-name=aarch64",
                        local.absolutePath
                    )
                    1 -> listOf("-f", local.absolutePath)
                    2 -> listOf("-h", local.absolutePath)
                    3 -> listOf(
                        "--syms",
                        "--demangle",
                        local.absolutePath
                    )
                    5 -> listOf(
                        "-d",
                        "--demangle",
                        "--arch-name=aarch64",
                        local.absolutePath
                    )
                    4 -> listOf(
                        "--dynamic-syms",
                        "--demangle",
                        local.absolutePath
                    )
                    8 -> listOf(
                        "--private-headers",
                        local.absolutePath
                    )
                    else -> error("Unknown inspection mode")
                }

                val builder = ProcessBuilder(
                    listOf(tool.absolutePath) + args
                ).redirectErrorStream(true)

                val env = builder.environment()
                env["LD_LIBRARY_PATH"] =
                    applicationInfo.nativeLibraryDir +
                    ":" + (env["LD_LIBRARY_PATH"] ?: "")

                val outputFile = File(
                    cacheDir,
                    "inspection-${System.currentTimeMillis()}.txt"
                )

                builder.redirectOutput(outputFile)

                val process = builder.start()
                activeProcess = process

                while (
                    !process.waitFor(
                        200,
                        java.util.concurrent.TimeUnit.MILLISECONDS
                    )
                ) {
                    if (inspectionCancelled) {
                        process.destroy()

                        if (
                            !process.waitFor(
                                500,
                                java.util.concurrent.TimeUnit.MILLISECONDS
                            )
                        ) {
                            process.destroyForcibly()
                        }
                        break
                    }
                }

                if (inspectionCancelled) {
                    if (process.isAlive) {
                        process.destroyForcibly()
                        process.waitFor()
                    }
                    error("Inspection cancelled")
                }

                val exit = process.exitValue()

                runOnUiThread {
                    inspectionOutputFile = outputFile
                    inspectionExitCode = exit
                    outputPageHistory.clear()
                    showOutputPage(0L)
                    progressBar.isIndeterminate = false
                    progressBar.progress = 100
                    progressText.text =
                        if (exit == 0) {
                            "Inspection complete"
                        } else {
                            "Inspection failed (exit code $exit)"
                        }
                }

            } catch (e: Exception) {
                val cancelled = inspectionCancelled

                runOnUiThread {
                    output.setText(
                        if (cancelled) {
                            "Inspection cancelled."
                        } else {
                            "Inspection error: ${e.message}"
                        }
                    )

                    progressBar.isIndeterminate = false
                    progressText.text =
                        if (cancelled) "Cancelled" else "Inspection failed"
                }
            } finally {
                activeProcess = null
                inspectionRunning = false

                runOnUiThread {
                    cancelInspectionButton.isEnabled = false
                    cancelInspectionButton.alpha = 0.5f
                    progressBar.isIndeterminate = false
                }
            }
        }
    }
}
