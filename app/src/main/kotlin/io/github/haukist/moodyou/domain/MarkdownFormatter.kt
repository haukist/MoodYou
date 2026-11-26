package io.github.haukist.moodyou.domain

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/**
 * Lightweight Markdown note helpers supporting bold, italic, strikethrough, and lists.
 *
 * Inline emphasis covers what the editor toolbar produces plus common combinations
 * (`***both***`, `*italic **bold***`, `**bold *italic***`); it is not a full CommonMark
 * delimiter-run parser, so unusual interleavings may render some markers literally.
 */
object MarkdownFormatter {
  private val NUMBERED_LINE = Regex("^(\\d+)\\.\\s*.*")
  private val BULLET_PREFIX = Regex("(?m)^-\\s+")
  private val SINGLE_STAR_ITALIC = Regex("(?<!\\*)\\*(?!\\*)([^*]+)\\*(?!\\*)")

  fun applyBold(text: String): String = appendOrWrapToken(text, "**", "**", "太字テキスト")

  fun applyItalic(text: String): String = appendOrWrapToken(text, "*", "*", "斜体テキスト")

  fun applyStrikethrough(text: String): String = appendOrWrapToken(text, "~~", "~~", "取り消し線")

  fun applyBulletList(text: String): String {
    if (text.isBlank()) return "- "
    val suffix = if (text.endsWith('\n')) "- " else "\n- "
    return text + suffix
  }

  fun applyNumberedList(text: String): String {
    if (text.isBlank()) return "1. "
    // With the cursor already on a fresh line, continue the numbering of the line above it.
    val lastLine = text.removeSuffix("\n").lineSequence().lastOrNull()?.trimStart().orEmpty()
    val nextNum = NUMBERED_LINE.find(lastLine)?.groupValues?.getOrNull(1)?.toIntOrNull()?.plus(1) ?: 1
    val suffix = if (text.endsWith('\n')) "$nextNum. " else "\n$nextNum. "
    return text + suffix
  }

  fun stripMarkdown(raw: String): String {
    if (raw.isEmpty()) return ""
    return raw
      .replace("**", "")
      .replace("~~", "")
      .replace(BULLET_PREFIX, "• ")
      .replace(SINGLE_STAR_ITALIC, "$1")
  }

  fun renderMarkdownAnnotatedString(raw: String): AnnotatedString {
    if (raw.isEmpty()) return AnnotatedString("")
    return buildAnnotatedString {
      val lines = raw.split('\n')
      lines.forEachIndexed { lineIdx, origLine ->
        val line = if (origLine.startsWith("- ")) "• " + origLine.drop(2) else origLine
        appendInlineMarkdown(line)
        if (lineIdx < lines.lastIndex) {
          append('\n')
        }
      }
    }
  }

  private fun AnnotatedString.Builder.appendInlineMarkdown(line: String) {
    var i = 0
    val len = line.length
    while (i < len) {
      when {
        line.startsWith("***", i) && line.indexOf("***", startIndex = i + 3) > i + 3 -> {
          val close = line.indexOf("***", startIndex = i + 3)
          pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
          appendInlineMarkdown(line.substring(i + 3, close))
          pop()
          i = close + 3
        }
        i + 1 < len && line[i] == '*' && line[i + 1] == '*' -> {
          var close = line.indexOf("**", startIndex = i + 2)
          // In "**bold *italic***" the bold closes with the last two stars of the run, while in
          // "**a***b*" it closes right away and the third star opens the italic.
          if (close != -1 && line.startsWith("***", close) && hasUnclosedItalic(line.substring(i + 2, close))) {
            close += 1
          }
          if (close != -1 && close > i + 2) {
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
            appendInlineMarkdown(line.substring(i + 2, close))
            pop()
            i = close + 2
          } else {
            append("**")
            i += 2
          }
        }
        i + 1 < len && line[i] == '~' && line[i + 1] == '~' -> {
          val close = line.indexOf("~~", startIndex = i + 2)
          if (close != -1 && close > i + 2) {
            pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
            appendInlineMarkdown(line.substring(i + 2, close))
            pop()
            i = close + 2
          } else {
            append("~~")
            i += 2
          }
        }
        line[i] == '*' -> {
          val close = findItalicClose(line, i + 1)
          if (close != -1 && close > i + 1) {
            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
            appendInlineMarkdown(line.substring(i + 1, close))
            pop()
            i = close + 1
          } else {
            append('*')
            i++
          }
        }
        else -> {
          append(line[i])
          i++
        }
      }
    }
  }

  /** True when [text] has an odd number of single `*` markers outside `**` pairs. */
  private fun hasUnclosedItalic(text: String): Boolean {
    var singles = 0
    var j = 0
    while (j < text.length) {
      when {
        text.startsWith("**", j) -> j += 2
        text[j] == '*' -> {
          singles++
          j++
        }
        else -> j++
      }
    }
    return singles % 2 == 1
  }

  /**
   * Index of the `*` closing an italic span that starts before [from], skipping nested `**bold**`
   * spans so "*italic **bold***" closes at its final star instead of inside the bold marker.
   */
  private fun findItalicClose(line: String, from: Int): Int {
    var j = from
    while (j < line.length) {
      if (line.startsWith("**", j)) {
        val boldClose = line.indexOf("**", startIndex = j + 2)
        if (boldClose == -1) return -1
        j = boldClose + 2
      } else if (line[j] == '*') {
        return j
      } else {
        j++
      }
    }
    return -1
  }

  private fun appendOrWrapToken(
    text: String,
    prefix: String,
    suffix: String,
    placeholder: String,
  ): String {
    if (text.isBlank()) return "$prefix$placeholder$suffix"
    val sep = if (text.endsWith(' ') || text.endsWith('\n')) "" else " "
    return "$text$sep$prefix$placeholder$suffix"
  }
}
