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
}
