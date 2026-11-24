package io.github.haukist.moodyou.domain

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/** Lightweight Markdown note helpers supporting bold, italic, strikethrough, and lists. */
object MarkdownFormatter {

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
    val lastLine = text.lineSequence().lastOrNull()?.trimStart().orEmpty()
    val nextNum = Regex("^(\\d+)\\.\\s*.*").find(lastLine)?.groupValues?.getOrNull(1)?.toIntOrNull()?.plus(1) ?: 1
    val suffix = if (text.endsWith('\n')) "$nextNum. " else "\n$nextNum. "
    return text + suffix
  }

  fun stripMarkdown(raw: String): String {
    if (raw.isEmpty()) return ""
    return raw
      .replace("**", "")
      .replace("~~", "")
      .replace(Regex("(?m)^-\\s+"), "• ")
      .replace(Regex("(?<!\\*)\\*(?!\\*)([^*]+)\\*(?!\\*)"), "$1")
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
        i + 1 < len && line[i] == '*' && line[i + 1] == '*' -> {
          val close = line.indexOf("**", startIndex = i + 2)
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
          val close = line.indexOf('*', startIndex = i + 1)
          if (close != -1 && close > i + 1) {
            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
            append(line.substring(i + 1, close))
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
