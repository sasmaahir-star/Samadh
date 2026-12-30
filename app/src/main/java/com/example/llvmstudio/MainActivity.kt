package com.example.llvmstudio

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.view.Gravity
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
    private var pendingHexBytes: ByteArray? = null
    private var previewByteCount = 0

    // Disk-backed inspection output paging for large ELF/SO files.
    private var inspectionOutputFile: File? = null
    private var outputPageStart = 0L
    private var outputPageEnd = 0L
    private var inspectionExitCode = -1
    private val outputPageSize = 48 * 1024
    private val outputPageHistory = mutableListOf<Long>()
    private lateinit var pageInfo: TextView
    private lateinit var previousPageButton: Button
    private lateinit var nextPageButton: Button

    private val pickFile = 1001
    private val saveFile = 1002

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
        showHome()
    }


    private fun showHome() {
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
            "Debugger", "ELF Analyzer"
        )

        val colors = listOf(
            blue, purple, green, cyan,
            orange, pink, purple, blue,
            cyan, green, orange, pink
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
                        "File Explorer", "Disassembler" -> showInspector(0)
                        "Functions" -> showInspector(5)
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

    private fun showFeature(name: String) {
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

    private fun showInspector(initialMode: Int = 0) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 10, 12, 10)
            setBackgroundColor(bg)
        }

        val title = TextView(this).apply {
            text = "⚡ LLVM Studio"
            textSize = 25f
            setTextColor(Color.rgb(90, 175, 255))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(6, 6, 6, 10)
        }

        pathLabel = TextView(this).apply {
            text = "📂  No ELF / SO / object file selected"
            textSize = 15f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            setPadding(14, 14, 14, 14)
            background = shape(panel, 14)
        }

        val choose = makeButton("📁  Choose ELF / .SO / .O", blue)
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

        val modeLabel = TextView(this).apply {
            text = "🛠️  SELECT OPERATION"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(90, 210, 230))
            setPadding(4, 10, 4, 4)
        }

        val command = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "⚙️  Full Disassembly (AArch64)",
                    "📋  Show ELF Headers",
                    "🧩  Show Sections",
                    "🔎  Static Symbols",
                    "🌐  Dynamic Symbols",
                    "🧬  Functions / Static Symbols",
                    "🔢  HEX Preview"
                )
            )
            setSelection(initialMode.coerceIn(0, 6))
        }

        val run = makeButton("▶️  RUN INSPECTION", green)
        run.setOnClickListener {
            runInspection(command.selectedItemPosition)
        }

        saveHexButton = makeButton("💾  SAVE EDITED HEX AS NEW FILE", pink).apply {
            isEnabled = false
            alpha = 0.55f
            setOnClickListener { saveHexCopy() }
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
            textSize = 15f
            gravity = Gravity.TOP
            setTextColor(Color.rgb(190, 225, 255))
            setHintTextColor(Color.GRAY)
            hint = "Inspection output appears here..."
            minLines = 18
            setPadding(12, 12, 12, 12)
            background = shape(panel, 12)
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(output)
        }

        root.addView(title)

        val homeButton = makeButton("← MAIN MENU", cyan)
        homeButton.setOnClickListener { showHome() }
        root.addView(homeButton, matchWrap())

        root.addView(pathLabel, matchWrap())
        addGap(root, 12)
        root.addView(choose, matchWrap())
        root.addView(modeLabel)
        root.addView(command, matchWrap())
        addGap(root, 10)
        root.addView(run, matchWrap())
        addGap(root, 8)
        root.addView(saveHexButton, matchWrap())
        root.addView(outputLabel)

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

        previousPageButton = makeButton("← PREVIOUS", cyan).apply {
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

        nextPageButton = makeButton("NEXT →", blue).apply {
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

        root.addView(pageInfo, matchWrap())
        root.addView(pageRow, matchWrap())

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        setContentView(root)
    }

    private fun shape(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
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

        if (requestCode == pickFile) {
            if (resultCode != RESULT_OK) {
                Toast.makeText(this, "File selection cancelled (code: $resultCode)", Toast.LENGTH_LONG).show()
                return
            }

            val uri = data?.data
            if (uri == null) {
                Toast.makeText(this, "Picker returned no file URI", Toast.LENGTH_LONG).show()
                return
            }

            selectedFile = uri
            pathLabel.text = "📂  " + getDisplayName(uri)
            output.setText("File selected successfully.\\nChoose an operation and tap RUN INSPECTION.")
            Toast.makeText(this, "File selected successfully", Toast.LENGTH_SHORT).show()
            return
        }

        if (resultCode != RESULT_OK) return

        if (requestCode == saveFile) {
            val destination = data?.data ?: return
            val source = selectedFile ?: return
            val editedPrefix = pendingHexBytes ?: return

            try {
                contentResolver.openInputStream(source).use { input ->
                    requireNotNull(input) { "Cannot read original file" }

                    val originalPrefix = readAtMost(input, editedPrefix.size)
                    require(originalPrefix.size == editedPrefix.size) {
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
            }
        }
    }

    private fun saveHexCopy() {
        try {
            val bytes = mutableListOf<Byte>()
            var expectedOffset = 0

            for (line in output.text.toString().lines()) {
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size < 2) continue
                if (!parts[0].matches(Regex("[0-9a-fA-F]{8}"))) continue

                require(parts[0].toLong(16) == expectedOffset.toLong()) {
                    "Invalid HEX offset"
                }

                for (part in parts.drop(1)) {
                    require(part.matches(Regex("[0-9a-fA-F]{2}"))) {
                        "Invalid HEX byte: $part"
                    }
                    bytes.add(part.toInt(16).toByte())
                    expectedOffset++
                }
            }

            require(bytes.isNotEmpty()) { "No HEX data found" }
            require(bytes.size == previewByteCount) {
                "HEX length changed. Keep all preview bytes before saving."
            }

            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE, "edited-copy.bin")
            }
            pendingHexBytes = bytes.toByteArray()
            startActivityForResult(intent, saveFile)

        } catch (e: Exception) {
            Toast.makeText(
                this, "HEX error: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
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
            output.setText(String(bytes, Charsets.UTF_8))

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

    private fun runInspection(mode: Int) {
        val uri = selectedFile ?: run {
            output.setText("Select a file first.")
            return
        }

        saveHexButton.isEnabled = false
        saveHexButton.alpha = 0.55f
        output.setText("Preparing inspection...\n")

        thread {
            try {
                val input = contentResolver.openInputStream(uri)
                    ?: error("Cannot open selected file")

                val local = File(cacheDir, "input.bin")
                input.use { src ->
                    local.outputStream().use { dst -> src.copyTo(dst) }
                }

                if (mode == 6) {
                    val bytes = local.inputStream().use {
                        readAtMost(it, 4096)
                    }

                    val hex = bytes.indices step 16
                    val text = buildString {
                        for (offset in hex) {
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
                        saveHexButton.isEnabled = bytes.isNotEmpty()
                        saveHexButton.alpha =
                            if (bytes.isNotEmpty()) 1f else 0.55f
                    }
                    return@thread
                }

                val tool = File(
                    applicationInfo.nativeLibraryDir,
                    "libllvm-objdump.so"
                )

                if (!tool.exists()) error("Bundled ARM64 llvm-objdump not found")
                if (!tool.canExecute()) error("llvm-objdump is not executable")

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
                    3, 5 -> listOf(
                        "--syms",
                        "--demangle",
                        local.absolutePath
                    )
                    4 -> listOf(
                        "--dynamic-syms",
                        "--demangle",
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

                // Keep the complete objdump output on disk instead of
                // loading a potentially enormous result into Android RAM.
                val outputFile = File(
                    cacheDir,
                    "inspection-${System.currentTimeMillis()}.txt"
                )

                builder.redirectOutput(outputFile)

                val process = builder.start()
                val exit = process.waitFor()

                runOnUiThread {
                    inspectionOutputFile = outputFile
                    inspectionExitCode = exit
                    outputPageHistory.clear()
                    showOutputPage(0L)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    output.setText(
                        "Inspection error: ${e.message}\n\nSee README.md."
                    )
                }
            }
        }
    }
}
