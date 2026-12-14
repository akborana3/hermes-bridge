package ai.hermes.bridge

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import android.text.util.Linkify
import android.widget.TextView
import java.util.regex.Pattern

/**
 * Small Markdown renderer for chat bubbles: headings, bullets, quotes, inline
 * bold/italic/code/links, and fenced code blocks (returned separately so the
 * UI can draw them as copyable cards).
 */
object Markdown {
    sealed class Block {
        data class Text(val span: CharSequence, val heading: Boolean = false) : Block()
        data class Code(val lang: String, val code: String) : Block()
    }

    private val TOKEN = Pattern.compile(
        "\\*\\*([^*\\n]+)\\*\\*" +          // 1 bold
        "|`([^`\\n]+)`" +                   // 2 inline code
        "|\\[([^\\]]+)]\\(([^)\\s]+)\\)" +  // 3,4 link
        "|(?<![*\\w])\\*([^*\\n]+)\\*(?![*\\w])" // 5 italic
    )

    fun blocks(md: String): List<Block> {
        val out = ArrayList<Block>()
        if (md.isBlank()) return out
        val lines = md.replace("\r\n", "\n").split("\n")
        val buf = StringBuilder()
        var heading = false
        var inFence = false
        var lang = ""
        val code = StringBuilder()

        fun flush() {
            val t = buf.toString().trim('\n')
            if (t.isNotBlank()) out.add(Block.Text(inline(t), heading))
            buf.clear(); heading = false
        }

        for (raw in lines) {
            val line = raw.trimEnd()
            if (line.trimStart().startsWith("```")) {
                if (!inFence) { flush(); inFence = true; lang = line.trim().removePrefix("```").trim(); code.clear() }
                else { out.add(Block.Code(lang, code.toString().trimEnd())); inFence = false }
                continue
            }
            if (inFence) { code.append(line).append('\n'); continue }
            val t = line.trim()
            when {
                t.isEmpty() -> buf.append("\n\n")
                t.startsWith("### ") -> { flush(); heading = true; buf.append(t.removePrefix("### ")) }
                t.startsWith("## ") -> { flush(); heading = true; buf.append(t.removePrefix("## ")) }
                t.startsWith("# ") -> { flush(); heading = true; buf.append(t.removePrefix("# ")) }
                t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ") ->
                    buf.append("•  ").append(t.substring(2)).append("\n")
                t.startsWith("> ") -> buf.append("❝ ").append(t.removePrefix("> ")).append("\n")
                t == "---" || t == "***" || t == "___" -> buf.append("\n\n")
                else -> buf.append(t).append("\n")
            }
        }
        if (inFence) out.add(Block.Code(lang, code.toString().trimEnd())) else flush()
        return out
    }

    /** Inline spans -> Spannable. */
    fun inline(src: String): CharSequence {
        val out = SpannableStringBuilder()
        val m = TOKEN.matcher(src)
        var last = 0
        while (m.find()) {
            if (m.start() > last) out.append(src, last, m.start())
            val start = out.length
            when {
                m.group(1) != null -> {
                    out.append(m.group(1))
                    out.setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(J.ink), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                m.group(2) != null -> {
                    out.append(m.group(2))
                    out.setSpan(TypefaceSpan("monospace"), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(0xFFD7F781.toInt()), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(0x1AFFFFFF), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                m.group(3) != null -> {
                    out.append(m.group(3))
                    out.setSpan(URLSpan(m.group(4)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(0xFF8FB8FF.toInt()), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                m.group(5) != null -> {
                    out.append(m.group(5))
                    out.setSpan(StyleSpan(android.graphics.Typeface.ITALIC), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            last = m.end()
        }
        if (last < src.length) out.append(src, last, src.length)
        try { Linkify.addLinks(out, Linkify.WEB_URLS) } catch (_: Exception) {}
        return out
    }

    /** Bind a rendered block to a TextView with the chat bubble's type. */
    fun render(tv: TextView, span: CharSequence, heading: Boolean = false) {
        tv.text = span
        tv.setTextSize(if (heading) 17f else 15f)
        tv.setTextColor(if (heading) J.ink else 0xFFEDEDF2.toInt())
        tv.typeface = if (heading) J.bold() else J.sans()
        tv.movementMethod = LinkMovementMethod.getInstance()
        tv.setTextIsSelectable(true)
        if (heading) tv.setPadding(0, 8, 0, 4)
    }
}
