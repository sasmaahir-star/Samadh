package com.example.llvmstudio

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import android.content.Intent
import android.net.Uri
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
    private val pickFile = 1001
    private val saveFile = 1002

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }
        val title = TextView(this).apply {
            text = "LLVM Studio  •  Android 15"
            textSize = 22f
            gravity = Gravity.CENTER_VERTICAL
        }
        pathLabel = TextView(this).apply { text = "No ELF / SO / object file selected" }
        val choose = Button(this).apply {
            text = "Choose ELF / .so / .o"
            setOnClickListener {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(i, pickFile)
            }
        }
        val command = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Disassemble (AArch64)", "Show headers", "Show sections", "Show symbols", "HEX preview"))
        }
        val run = Button(this).apply {
            text = "Run inspection"
            setOnClickListener { runInspection(command.selectedItemPosition) }
        }
        output = EditText(this).apply {
            setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 12f
            gravity = Gravity.TOP
            hint = "Inspection output appears here…"
            minLines = 14
        }
        val scroll = ScrollView(this).apply { addView(output) }
        root.addView(title)
        root.addView(pathLabel)
        root.addView(choose)
        root.addView(command)
        root.addView(run)

        saveHexButton = Button(this).apply {
            text = "Save Edited HEX as New File"
            isEnabled = false
            setOnClickListener { saveHexCopy() }
        }
        root.addView(saveHexButton)
        root.addView(TextView(this).apply { text = "Read-only inspection • output can be copied or saved" })
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (resultCode != RESULT_OK) return

        if (requestCode == pickFile) {
            selectedFile = data?.data
            pathLabel.text = selectedFile?.lastPathSegment ?: "Selected file"
        } else if (requestCode == saveFile) {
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
                    this,
                    "Full file saved as a new copy",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "Save error: ${e.message}",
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
            Toast.makeText(this, "HEX error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray {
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

    private fun runInspection(mode: Int) {
        val uri = selectedFile ?: run { output.setText("Select a file first."); return }
        saveHexButton.isEnabled = false
        output.setText("Preparing inspection…\n")
        thread {
            try {
                val input = contentResolver.openInputStream(uri) ?: error("Cannot open selected file")
                val local = File(cacheDir, "input.bin")
                input.use { src -> local.outputStream().use { dst -> src.copyTo(dst) } }

                if (mode == 4) {
                    val bytes = local.inputStream().use { readAtMost(it, 4096) }
                    val hex = bytes.indices step 16
                    val text = buildString {
                        for (offset in hex) {
                            val slice = bytes.sliceArray(offset until minOf(offset + 16, bytes.size))
                            append("%08x  ".format(offset))
                            append(slice.joinToString(" ") { "%02x".format(it) })
                            append("\n")
                        }
                        append("\nHEX preview only (first 4096 bytes).")
                    }
                    runOnUiThread {
                        output.setText(text)
                        previewByteCount = bytes.size
                        saveHexButton.isEnabled = bytes.isNotEmpty()
                    }
                    return@thread
                }

                // Execute LLVM from Android's extracted native library directory.
                val tool = File(applicationInfo.nativeLibraryDir, "libllvm-objdump.so")
                if (!tool.exists()) error("Bundled ARM64 llvm-objdump not found")
                if (!tool.canExecute()) error("llvm-objdump is not executable")

                val args = when (mode) {
                    0 -> listOf("-d", "--arch-name=aarch64", local.absolutePath)
                    1 -> listOf("-f", local.absolutePath)
                    2 -> listOf("-h", local.absolutePath)
                    else -> listOf("-t", local.absolutePath)
                }

                val builder = ProcessBuilder(listOf(tool.absolutePath) + args)
                    .redirectErrorStream(true)

                // Resolve LLVM shared libraries packaged in jniLibs/arm64-v8a.
                val env = builder.environment()
                env["LD_LIBRARY_PATH"] = applicationInfo.nativeLibraryDir +
                    ":" + (env["LD_LIBRARY_PATH"] ?: "")

                val process = builder.start()
                val result = InputStreamReader(process.inputStream).readText()
                val exit = process.waitFor()
                runOnUiThread { output.setText("$result\n[exit code: $exit]") }
            } catch (e: Exception) {
                runOnUiThread { output.setText("Inspection error: ${e.message}\n\nSee README.md.") }
            }
        }
    }
}
