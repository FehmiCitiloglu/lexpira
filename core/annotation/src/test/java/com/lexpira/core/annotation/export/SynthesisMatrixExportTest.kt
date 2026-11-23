package com.lexpira.core.annotation.export

import com.lexpira.core.annotation.model.MatrixCell
import com.lexpira.core.annotation.model.MatrixCellId
import com.lexpira.core.annotation.model.MatrixColumn
import com.lexpira.core.annotation.model.MatrixColumnId
import com.lexpira.core.annotation.model.MatrixColumnType
import com.lexpira.core.annotation.model.MatrixId
import com.lexpira.core.annotation.model.SynthesisMatrix
import com.lexpira.core.annotation.model.SynthesisMatrixDetail
import com.lexpira.core.document.DocumentId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SynthesisMatrixExportTest {

    private fun sampleDetail(): SynthesisMatrixDetail {
        val mId = MatrixId("mat-1")
        val colMethod = MatrixColumn(MatrixColumnId("c-method"), mId, "Methodology", 0, MatrixColumnType.TEXT)
        val colFind = MatrixColumn(MatrixColumnId("c-find"), mId, "Key Findings", 1, MatrixColumnType.TEXT)
        val colScore = MatrixColumn(MatrixColumnId("c-score"), mId, "Rigor", 2, MatrixColumnType.RATING)

        return SynthesisMatrixDetail(
            matrix = SynthesisMatrix(
                id = mId,
                title = "Transformer Survey & Analysis",
                description = "Comparison of 2017-2024 architectures",
                collectionId = null,
                createdAt = 1000L,
                updatedAt = 2000L,
            ),
            columns = listOf(colScore, colMethod, colFind), // deliberately unsorted to verify sortOrder sorting
            cells = listOf(
                MatrixCell(
                    id = MatrixCellId("cell-1"),
                    matrixId = mId,
                    documentId = DocumentId("doc-b"),
                    columnId = colMethod.id,
                    content = "Multi-head | self-attention\n6 layers",
                    linkedAnnotationIds = listOf("ann-1"),
                    updatedAt = 1500L,
                ),
                MatrixCell(
                    id = MatrixCellId("cell-2"),
                    matrixId = mId,
                    documentId = DocumentId("doc-b"),
                    columnId = colFind.id,
                    content = "28.4 BLEU, 95% accuracy on WMT_14 \"test\"",
                    linkedAnnotationIds = emptyList(),
                    updatedAt = 1600L,
                ),
                MatrixCell(
                    id = MatrixCellId("cell-3"),
                    matrixId = mId,
                    documentId = DocumentId("doc-a"),
                    columnId = colMethod.id,
                    content = "Masked LM pre-training",
                    linkedAnnotationIds = emptyList(),
                    updatedAt = 1700L,
                ),
                MatrixCell(
                    id = MatrixCellId("cell-4"),
                    matrixId = mId,
                    documentId = DocumentId("doc-a"),
                    columnId = colScore.id,
                    content = "5/5",
                    linkedAnnotationIds = emptyList(),
                    updatedAt = 1800L,
                ),
            ),
        )
    }

    private val titles = mapOf(
        "doc-b" to "Attention Is All You Need",
        "doc-a" to "BERT: Pre-training",
    )

    @Test
    fun `markdown export sorts columns by sortOrder, sorts rows by title, escapes pipes and line breaks`() {
        val md = SynthesisMatrixExporter.toMarkdownTable(sampleDetail(), titles)
        assertTrue(md.startsWith("# Transformer Survey & Analysis"))
        assertTrue(md.contains("| Paper | Methodology | Key Findings | Rigor |"))
        assertTrue(md.contains("| --- | --- | --- | --- |"))
        // Row A ("Attention...") precedes Row B ("BERT...")
        val attnIdx = md.indexOf("| Attention Is All You Need |")
        val bertIdx = md.indexOf("| BERT: Pre-training |")
        assertTrue("Attention row should appear before BERT row", attnIdx in 0 until bertIdx)
        // Pipe escaped and newline converted to <br>
        assertTrue(md.contains("Multi-head \\| self-attention<br>6 layers"))
    }

    @Test
    fun `csv export follows RFC-4180 quoting for commas, quotes and newlines`() {
        val csv = SynthesisMatrixExporter.toCsv(sampleDetail(), titles)
        val lines = csv.split("\r\n")
        assertEquals("Paper,Methodology,Key Findings,Rigor", lines[0])
        assertTrue(csv.contains("\"Multi-head | self-attention\n6 layers\""))
        assertTrue(csv.contains("\"28.4 BLEU, 95% accuracy on WMT_14 \"\"test\"\"\""))
        assertTrue(csv.contains("BERT: Pre-training,Masked LM pre-training,,5/5\r\n"))
    }

    @Test
    fun `latex tabular export emits valid booktabs environment with escaped LaTeX special characters`() {
        val tex = SynthesisMatrixExporter.toLatexTabular(sampleDetail(), titles)
        assertTrue(tex.contains("\\begin{table}[htbp]"))
        assertTrue(tex.contains("\\caption{Transformer Survey \\& Analysis}"))
        assertTrue(tex.contains("\\begin{tabular}{lp{3.2cm}p{3.2cm}p{3.2cm}}"))
        assertTrue(tex.contains("\\toprule"))
        assertTrue(tex.contains("\\textbf{Paper} & \\textbf{Methodology} & \\textbf{Key Findings} & \\textbf{Rigor} \\\\"))
        assertTrue(tex.contains("\\midrule"))
        assertTrue(tex.contains("95\\% accuracy on WMT\\_14"))
        assertTrue(tex.contains("Multi-head | self-attention \\newline 6 layers"))
        assertTrue(tex.contains("\\bottomrule"))
        assertTrue(tex.contains("\\end{tabular}"))
        assertTrue(tex.contains("\\end{table}"))
    }

    @Test
    fun `markdown, csv and latex exports are byte-for-byte deterministic`() {
        val d = sampleDetail()
        assertEquals(
            SynthesisMatrixExporter.toMarkdownTable(d, titles),
            SynthesisMatrixExporter.toMarkdownTable(d, titles),
        )
        assertEquals(
            SynthesisMatrixExporter.toCsv(d, titles),
            SynthesisMatrixExporter.toCsv(d, titles),
        )
        assertEquals(
            SynthesisMatrixExporter.toLatexTabular(d, titles),
            SynthesisMatrixExporter.toLatexTabular(d, titles),
        )
    }
}
