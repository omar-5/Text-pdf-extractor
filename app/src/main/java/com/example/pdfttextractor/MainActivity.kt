package com.example.pdfttextractor

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.InputStreamReader
import java.io.OutputStreamWriter

private val pageNumberLine = Regex(
    """(?i)^\s*[-|]?\s*(?:page\s*)?\d{1,4}(?:\s*(?:of|/)\s*\d{1,4})?\s*[-|]?\s*$"""
)

private data class ExtractionSection(
    val text: String,
    val pageStart: Int?,
    val pageEnd: Int?,
    val error: String? = null
)

class MainActivity : ComponentActivity() {
    private lateinit var statusView: TextView
    private lateinit var extractionView: TextView
    private var currentSections: List<ExtractionSection>? = null

    private val openPdf = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.takeIf { it.resultCode == Activity.RESULT_OK }
            ?.data?.data
            ?: return@registerForActivityResult

        statusView.text = "Extracting text..."
        extractionView.text = ""
        currentSections = null
        Thread {
            val extractedSections = try {
                contentResolver.openInputStream(uri)?.use { input ->
                    PDDocument.load(input).use { document ->
                        (1..document.numberOfPages).map { pageNumber ->
                            try {
                                val pageText = PDFTextStripper().apply {
                                    startPage = pageNumber
                                    endPage = pageNumber
                                }.getText(document)
                                ExtractionSection(
                                    text = removePageNumberLines(pageText),
                                    pageStart = pageNumber,
                                    pageEnd = pageNumber
                                )
                            } catch (error: Exception) {
                                ExtractionSection(
                                    text = "",
                                    pageStart = pageNumber,
                                    pageEnd = pageNumber,
                                    error = error.message ?: "Unknown parsing error"
                                )
                            }
                        }
                    }
                } ?: throw IllegalStateException("Could not open the selected PDF.")
            } catch (error: Exception) {
                runOnUiThread {
                    statusView.text = "Failed to extract text: ${error.message}"
                }
                return@Thread
            }

            runOnUiThread {
                currentSections = extractedSections
                statusView.text = if (extractedSections.isEmpty()) {
                    "The selected PDF has no pages."
                } else {
                    ""
                }
                showSections(extractedSections)
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val openButton = Button(this).apply {
            text = "Open PDF"
            setOnClickListener {
                openPdf.launch(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/pdf"
                    }
                )
            }
        }

        val saveButton = Button(this).apply {
            text = "Save extraction"
            setOnClickListener { saveExtraction() }
        }

        val loadButton = Button(this).apply {
            text = "Load saved"
            setOnClickListener { loadExtraction() }
        }

        val savedExtractionButtons = LinearLayout(this).apply {
            addView(saveButton, LinearLayout.LayoutParams(0, -2, 1f))
            addView(loadButton, LinearLayout.LayoutParams(0, -2, 1f))
        }

        statusView = TextView(this).apply {
            text = "Select a PDF to extract its text."
            textSize = 16f
        }

        extractionView = TextView(this).apply {
            textSize = 16f
            setTextIsSelectable(true)
        }

        val output = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(statusView)
            addView(extractionView)
        }

        val scrollView = ScrollView(this).apply {
            addView(output)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        root.addView(openButton)
        root.addView(savedExtractionButtons)
        root.addView(scrollView)
        setContentView(root)
    }

    private fun showSections(sections: List<ExtractionSection>) {
        val output = SpannableStringBuilder()
        sections.forEachIndexed { index, section ->
            if (index > 0) output.append("\n\n")

            val pageLabel = when {
                section.pageStart == null -> "Page unknown"
                section.pageEnd == null || section.pageEnd == section.pageStart ->
                    "Page ${section.pageStart}"
                else -> "Pages ${section.pageStart}-${section.pageEnd}"
            }
            val headerStart = output.length
            output.append(pageLabel).append('\n')
            output.setSpan(
                StyleSpan(Typeface.BOLD),
                headerStart,
                output.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            output.setSpan(
                ForegroundColorSpan(Color.rgb(45, 80, 120)),
                headerStart,
                output.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            output.setSpan(
                RelativeSizeSpan(0.9f),
                headerStart,
                output.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            output.append(
                when {
                    section.error != null -> "Could not parse this page: ${section.error}"
                    section.text.isBlank() -> "No text found on this page."
                    else -> section.text
                }
            )
        }
        extractionView.text = output
    }

    private fun saveExtraction() {
        val sections = currentSections
        if (sections == null) {
            statusView.text = "Extract a PDF before saving."
            return
        }

        statusView.text = "Saving extraction..."
        Thread {
            try {
                openFileOutput(SAVED_EXTRACTION_FILE, MODE_PRIVATE).use { output ->
                    JsonWriter(OutputStreamWriter(output, Charsets.UTF_8)).use { writer ->
                        writer.beginObject()
                        writer.name("sections").beginArray()
                        sections.forEach { section ->
                            writer.beginObject()
                            writer.name("text").value(section.text)
                            writer.name("page_start")
                            writeNullableInt(writer, section.pageStart)
                            writer.name("page_end")
                            writeNullableInt(writer, section.pageEnd)
                            writer.name("error")
                            if (section.error == null) writer.nullValue()
                            else writer.value(section.error)
                            writer.endObject()
                        }
                        writer.endArray()
                        writer.endObject()
                    }
                }
                runOnUiThread { statusView.text = "Extraction saved." }
            } catch (error: Exception) {
                runOnUiThread {
                    statusView.text = "Failed to save extraction: ${error.message}"
                }
            }
        }.start()
    }

    private fun loadExtraction() {
        statusView.text = "Loading saved extraction..."
        Thread {
            try {
                val sections = openFileInput(SAVED_EXTRACTION_FILE).use { input ->
                    readSavedSections(JsonReader(InputStreamReader(input, Charsets.UTF_8)))
                }
                runOnUiThread {
                    currentSections = sections
                    statusView.text = "Loaded saved extraction."
                    showSections(sections)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    statusView.text = if (error is java.io.FileNotFoundException) {
                        "No saved extraction was found."
                    } else {
                        "Failed to load extraction: ${error.message}"
                    }
                }
            }
        }.start()
    }
}

private const val SAVED_EXTRACTION_FILE = "saved_extraction.json"

private fun writeNullableInt(writer: JsonWriter, value: Int?) {
    if (value == null) writer.nullValue() else writer.value(value)
}

private fun readSavedSections(reader: JsonReader): List<ExtractionSection> {
    val sections = mutableListOf<ExtractionSection>()
    var legacyText: String? = null
    reader.use {
        it.beginObject()
        while (it.hasNext()) {
            when (it.nextName()) {
                "sections" -> {
                    it.beginArray()
                    while (it.hasNext()) sections.add(readSavedSection(it))
                    it.endArray()
                }
                "text" -> legacyText = if (it.peek() == JsonToken.NULL) {
                    it.nextNull()
                    null
                } else {
                    it.nextString()
                }
                else -> it.skipValue()
            }
        }
        it.endObject()
    }
    if (sections.isEmpty()) legacyText?.let { sections.add(ExtractionSection(it, null, null)) }
    return sections
}

private fun readSavedSection(reader: JsonReader): ExtractionSection {
    var text = ""
    var pageStart: Int? = null
    var pageEnd: Int? = null
    var error: String? = null
    reader.beginObject()
    while (reader.hasNext()) {
        when (reader.nextName()) {
            "text" -> text = if (reader.peek() == JsonToken.NULL) {
                reader.nextNull()
                ""
            } else {
                reader.nextString()
            }
            "page_start" -> pageStart = readNullableInt(reader)
            "page_end" -> pageEnd = readNullableInt(reader)
            "error" -> error = if (reader.peek() == JsonToken.NULL) {
                reader.nextNull()
                null
            } else {
                reader.nextString()
            }
            else -> reader.skipValue()
        }
    }
    reader.endObject()
    return ExtractionSection(text, pageStart, pageEnd, error)
}

private fun readNullableInt(reader: JsonReader): Int? =
    if (reader.peek() == JsonToken.NULL) {
        reader.nextNull()
        null
    } else {
        reader.nextInt()
    }

private fun removePageNumberLines(pageText: String): String {
    val lines = pageText.lines()
    val firstContentLine = lines.indexOfFirst { it.isNotBlank() }
    val lastContentLine = lines.indexOfLast { it.isNotBlank() }

    return lines.filterIndexed { index, line ->
        val isPageBoundary = index == firstContentLine || index == lastContentLine
        !isPageBoundary || !pageNumberLine.matches(line)
    }.joinToString("\n").trim()
}
