package com.example.pdfttextractor

import android.app.Activity
import android.content.Intent
import android.os.Bundle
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

private val pageNumberLine = Regex(
    """(?i)^\s*[-|]?\s*(?:page\s*)?\d{1,4}(?:\s*(?:of|/)\s*\d{1,4})?\s*[-|]?\s*$"""
)

class MainActivity : ComponentActivity() {
    private lateinit var statusView: TextView

    private val openPdf = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.takeIf { it.resultCode == Activity.RESULT_OK }
            ?.data?.data
            ?: return@registerForActivityResult

        statusView.text = "Extracting text..."
        Thread {
            val extractedText = try {
                contentResolver.openInputStream(uri)?.use { input ->
                    PDDocument.load(input).use { document ->
                        (1..document.numberOfPages)
                            .map { pageNumber ->
                                val pageText = PDFTextStripper().apply {
                                    startPage = pageNumber
                                    endPage = pageNumber
                                }.getText(document)
                                removePageNumberLines(pageText)
                            }
                            .filter { it.isNotBlank() }
                            .joinToString("\n\n")
                    }
                } ?: "Could not open the selected PDF."
            } catch (error: Exception) {
                "Failed to extract text: ${error.message}"
            }

            runOnUiThread {
                statusView.text = extractedText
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

        statusView = TextView(this).apply {
            text = "Select a PDF to extract its text."
            textSize = 16f
            setTextIsSelectable(true)
        }

        val scrollView = ScrollView(this).apply {
            addView(statusView)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        root.addView(openButton)
        root.addView(scrollView)
        setContentView(root)
    }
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
