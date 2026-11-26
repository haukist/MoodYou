package io.github.haukist.moodyou.domain

import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownFormatterTest {

  @Test
  fun markdownToolHelpers_formatListsAndInlineMarkers() {
    assertEquals("**太字テキスト**", MarkdownFormatter.applyBold(""))
    assertEquals("メモ *斜体テキスト*", MarkdownFormatter.applyItalic("メモ"))
    assertEquals("済み ~~取り消し線~~", MarkdownFormatter.applyStrikethrough("済み"))
    assertEquals("- \n- ", MarkdownFormatter.applyBulletList("- "))
    assertEquals("1. First\n2. ", MarkdownFormatter.applyNumberedList("1. First"))
  }

  @Test
  fun renderMarkdownAnnotatedString_appliesBoldItalicStrikethroughAndBullets() {
    val raw = "- **散歩**と*読書*をして~~夜更かし~~しなかった"
    val rendered = MarkdownFormatter.renderMarkdownAnnotatedString(raw)

    assertEquals("• 散歩と読書をして夜更かししなかった", rendered.text)
    assertTrue(rendered.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    assertTrue(rendered.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
    assertTrue(rendered.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
    assertEquals("• 散歩と読書をして夜更かししなかった", MarkdownFormatter.stripMarkdown(raw))
  }

  @Test
  fun renderMarkdownAnnotatedString_handlesCombinedAndNestedEmphasis() {
    val boldItalic = MarkdownFormatter.renderMarkdownAnnotatedString("***強調***です")
    assertEquals("強調です", boldItalic.text)
    val span = boldItalic.spanStyles.single()
    assertEquals(FontWeight.Bold, span.item.fontWeight)
    assertEquals(FontStyle.Italic, span.item.fontStyle)
    assertEquals(0 to 2, span.start to span.end)

    val italicWithBold = MarkdownFormatter.renderMarkdownAnnotatedString("*斜体 **太字***")
    assertEquals("斜体 太字", italicWithBold.text)
    val italic = italicWithBold.spanStyles.single { it.item.fontStyle == FontStyle.Italic }
    val bold = italicWithBold.spanStyles.single { it.item.fontWeight == FontWeight.Bold }
    assertEquals(0 to 5, italic.start to italic.end)
    assertEquals(3 to 5, bold.start to bold.end)

    val boldWithItalic = MarkdownFormatter.renderMarkdownAnnotatedString("**太字 *斜体***")
    assertEquals("太字 斜体", boldWithItalic.text)
    assertEquals(0 to 5, boldWithItalic.spanStyles.single { it.item.fontWeight == FontWeight.Bold }.let { it.start to it.end })
    assertEquals(3 to 5, boldWithItalic.spanStyles.single { it.item.fontStyle == FontStyle.Italic }.let { it.start to it.end })

    val boldThenItalic = MarkdownFormatter.renderMarkdownAnnotatedString("**太字***斜体*")
    assertEquals("太字斜体", boldThenItalic.text)
    assertEquals(0 to 2, boldThenItalic.spanStyles.single { it.item.fontWeight == FontWeight.Bold }.let { it.start to it.end })
    assertEquals(2 to 4, boldThenItalic.spanStyles.single { it.item.fontStyle == FontStyle.Italic }.let { it.start to it.end })

    // Unmatched markers stay literal.
    assertEquals("a * b", MarkdownFormatter.renderMarkdownAnnotatedString("a * b").text)
  }

  @Test
  fun applyNumberedList_continuesNumberingFromTheLineAboveTheCursor() {
    assertEquals("1. a\n2. b\n3. ", MarkdownFormatter.applyNumberedList("1. a\n2. b\n"))
    // A blank line ends the list, so numbering restarts.
    assertEquals("1. a\n\n1. ", MarkdownFormatter.applyNumberedList("1. a\n\n"))
  }
}
