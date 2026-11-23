package com.lexpira.feature.research

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.lexpira.core.common.preferences.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RichAcademicMarkdownTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `parser handles H1-H3, emphasis, checklists, tables, figure excerpts, wiki-links and math blocks`() {
        val md = """
            # Main Heading
            ## Section
            ### Subsection
            Paragraph with **bold**, *italic*, ~~strike~~, `code`, [[Target Note]], and ${'$'}x_i^2 + \alpha${'$'}.
            - [ ] Unchecked item
            - [x] Checked item
            | Model | F1 |
            | --- | --- |
            | BERT | 92.1 |
            ![Architecture diagram](excerpt://fig-42)
            ${'$'}${'$'}
            \frac{a + b}{c} = \sqrt{d}
            ${'$'}${'$'}
        """.trimIndent()

        val blocks = RichAcademicMarkdownParser.parseBlocks(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading && (blocks[0] as MarkdownBlock.Heading).level == 1)
        assertTrue(blocks[1] is MarkdownBlock.Heading && (blocks[1] as MarkdownBlock.Heading).level == 2)
        assertTrue(blocks[2] is MarkdownBlock.Heading && (blocks[2] as MarkdownBlock.Heading).level == 3)

        val para = blocks[3] as MarkdownBlock.Paragraph
        assertTrue(para.inlines.any { it is InlineNode.Bold })
        assertTrue(para.inlines.any { it is InlineNode.Italic })
        assertTrue(para.inlines.any { it is InlineNode.Strikethrough })
        assertTrue(para.inlines.any { it is InlineNode.InlineCode })
        assertTrue(para.inlines.any { it is InlineNode.WikiLink && it.target == "Target Note" })
        assertTrue(para.inlines.any { it is InlineNode.InlineMath && it.latex.contains("\\alpha") })

        val task1 = blocks[4] as MarkdownBlock.TaskItem
        val task2 = blocks[5] as MarkdownBlock.TaskItem
        assertFalse(task1.checked)
        assertTrue(task2.checked)

        val table = blocks[6] as MarkdownBlock.Table
        assertEquals(2, table.headers.size)
        assertEquals(1, table.rows.size)

        val img = blocks[7] as MarkdownBlock.ExcerptImage
        assertEquals("Architecture diagram", img.caption)
        assertEquals("fig-42", img.excerptId)

        val mathBlock = blocks[8] as MarkdownBlock.MathBlock
        assertEquals("\\frac{a + b}{c} = \\sqrt{d}", mathBlock.latex)
    }

    @Test
    fun `toggleTaskAtLine flips unchecked and checked markdown lines accurately`() {
        val original = "# Plan\n- [ ] Check baselines\n- [x] Read intro"
        val afterCheck = RichAcademicMarkdownParser.toggleTaskAtLine(original, 1)
        assertEquals("# Plan\n- [x] Check baselines\n- [x] Read intro", afterCheck)
        val afterUncheck = RichAcademicMarkdownParser.toggleTaskAtLine(afterCheck, 2)
        assertEquals("# Plan\n- [x] Check baselines\n- [ ] Read intro", afterUncheck)
    }

    @Test
    fun `offline LaTeX math parser resolves Greek symbols, fractions, roots, scripts and matrices`() {
        val fracAst = OfflineLatexMathParser.parse("\\frac{\\alpha + \\beta}{\\gamma}")
        assertTrue(fracAst is MathNode.Fraction)
        val rendered = OfflineLatexMathParser.toPlainUnicode(fracAst)
        assertTrue(rendered.contains("α"))
        assertTrue(rendered.contains("β"))
        assertTrue(rendered.contains("γ"))

        val sumAst = OfflineLatexMathParser.parse("\\sum_{i=1}^{n} x_i \\in \\mathbb{R}")
        val sumText = OfflineLatexMathParser.toPlainUnicode(sumAst)
        assertTrue(sumText.contains("∑"))
        assertTrue(sumText.contains("∈"))
        assertTrue(sumText.contains("ℝ"))

        val matAst = OfflineLatexMathParser.parse("\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}")
        assertTrue(matAst is MathNode.Matrix)
        assertEquals(2, (matAst as MathNode.Matrix).rows.size)
    }

    @Test
    fun `academic templates provide all 4 frameworks in both Turkish and English`() {
        val en = AcademicNoteTemplates.forLanguage(AppLanguage.ENGLISH)
        val tr = AcademicNoteTemplates.forLanguage(AppLanguage.TURKISH)
        assertEquals(4, en.size)
        assertEquals(4, tr.size)
        assertEquals(AcademicTemplateId.entries.toSet(), en.map { it.id }.toSet())
        assertEquals(AcademicTemplateId.entries.toSet(), tr.map { it.id }.toSet())
        assertTrue(en.all { it.markdownBody.isNotBlank() })
        assertTrue(tr.all { it.markdownBody.isNotBlank() })
    }

    @Test
    fun `RichAcademicMarkdownView renders headings, table, math block and triggers task toggle`() {
        var toggledLine = -1
        val sample = """
            # Literature Notes
            - [ ] Verify dataset split
            | Metric | Value |
            | --- | --- |
            | BLEU | 28.4 |
            ${'$'}${'$'}
            \frac{a}{b}
            ${'$'}${'$'}
        """.trimIndent()

        compose.setContent {
            MaterialTheme {
                RichAcademicMarkdownView(
                    text = sample,
                    onToggleTask = { line -> toggledLine = line },
                )
            }
        }

        compose.onNodeWithText("Literature Notes").assertIsDisplayed()
        compose.onNodeWithText("Verify dataset split").assertIsDisplayed()
        compose.onNodeWithText("BLEU").assertIsDisplayed()
        compose.onNodeWithText("28.4").assertIsDisplayed()
        compose.onNode(isToggleable()).performClick()
        assertEquals(1, toggledLine)
    }
}
