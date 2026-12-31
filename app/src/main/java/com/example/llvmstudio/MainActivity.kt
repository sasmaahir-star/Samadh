package com.example.llvmstudio

import android.app.Activity
import android.os.Bundle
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
    private val outputBookmarks = mutableListOf<Pair<String, Long>>()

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
            , "String Analyzer"
        )

        val colors = listOf(
            blue, purple, green, cyan,
            orange, pink, purple, blue,
            cyan, green, orange, pink
            , purple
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
                    "🔢  HEX Preview",
                      "🔤  String Analyzer"
                )
            )
            setSelection(initialMode.coerceIn(0, 7))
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

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        title.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        headerRow.addView(
            title,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val moreButton = makeButton("⋮", purple).apply {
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
                    "🧬 Functions / Static Symbols",
                    "🔢 HEX Preview",
                    "🔤 String Analyzer"
                )

                operations.forEachIndexed { index, name ->
                    popup.menu.add(0, index, index, name)
                }

                popup.setOnMenuItemClickListener { item ->
                    val mode = item.itemId
                    if (mode == 7) {
                        val lengthInput = EditText(this@MainActivity).apply {
                            hint = "Minimum string length"
                            inputType = android.text.InputType.TYPE_CLASS_NUMBER
                            setSingleLine(true)
                            setText("4")
                        }
                        android.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle("String Analyzer")
                            .setMessage("Enter minimum string length (1-256)")
                            .setView(lengthInput)
                            .setNegativeButton("CANCEL", null)
                            .setPositiveButton("SCAN") { _, _ ->
                                stringMinLengthInput = lengthInput
                                runInspection(7)
                            }
                            .show()
                    } else {
                        runInspection(mode)
                    }
                    true
                }
                popup.show()
            }
        }
        headerRow.addView(moreButton)
        root.addView(headerRow, matchWrap())

        val homeButton = makeButton("← MAIN MENU", cyan)
        homeButton.setOnClickListener { showHome() }
        root.addView(homeButton, matchWrap())

        root.addView(pathLabel, matchWrap())
        addGap(root, 12)
        root.addView(choose, matchWrap())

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

        cancelInspectionButton = makeButton("CANCEL INSPECTION", pink).apply {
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

        root.addView(progressText, matchWrap())
        root.addView(progressBar, matchWrap())
        root.addView(cancelInspectionButton, matchWrap())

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

        searchInput = EditText(this).apply {
            hint = "Search function / symbol / instruction"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
            background = shape(panel, 8)
            setPadding(10, 8, 10, 8)
        }
        root.addView(searchInput, matchWrap())

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val searchButton = makeButton("SEARCH", purple).apply {
            setOnClickListener { searchOutput() }
        }
        val previousMatchButton = makeButton("← MATCH", cyan).apply {
            setOnClickListener { moveSearch(-1) }
        }
        val nextMatchButton = makeButton("MATCH →", blue).apply {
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
        root.addView(searchRow, matchWrap())

        jumpInput = EditText(this).apply {
            hint = "Output byte offset (decimal or 0xHEX)"
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
            background = shape(panel, 8)
            setPadding(10, 8, 10, 8)
        }
        root.addView(jumpInput, matchWrap())

        val navigationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val jumpButton = makeButton("GO TO OFFSET", orange).apply {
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

        val bookmarkButton = makeButton("SAVE BOOKMARK", green).apply {
            setOnClickListener { saveOutputBookmark() }
        }

        val openBookmarkButton = makeButton("OPEN LAST", pink).apply {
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
        root.addView(navigationRow, matchWrap())

        searchStatus = TextView(this).apply {
            text = "Search ready. Bookmarks are kept for this session."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(4, 5, 4, 5)
        }
        root.addView(searchStatus, matchWrap())

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        setContentView(root)

        if (initialMode == 7) {
            moreButton.performClick()
        }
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
                    searchStatus.text = "Search error: ${e.message}"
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
            if (overflow) {
                overflow = false
                candidateSize = 0
                candidateStart = -1L
                return
            }

            if (candidateSize == 0) return

            try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)

                val decoded = decoder.decode(
                    java.nio.ByteBuffer.wrap(candidate, 0, candidateSize)
                ).toString()

                val codePoints = decoded.codePoints()
                val valid = codePoints.allMatch { cp ->
                    !Character.isISOControl(cp) &&
                    Character.getType(cp) != Character.FORMAT.toInt() &&
                    Character.getType(cp) != Character.LINE_SEPARATOR.toInt() &&
                    Character.getType(cp) != Character.PARAGRAPH_SEPARATOR.toInt()
                }

                if (valid && decoded.codePointCount(0, decoded.length) >= minimumLength) {
                    writer.write("0x%016X".format(java.util.Locale.US, candidateStart))
                    writer.write("\t")
                    writer.write(decoded)
                    writer.newLine()
                    stringCount++
                }
            } catch (_: java.nio.charset.CharacterCodingException) {
                // Invalid UTF-8 sequences are not reported as strings.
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
                                        overflow = true
                                        candidateSize = 0
                                        candidateStart = -1L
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
                        "Inspection complete (exit code $exit)"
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
