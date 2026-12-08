package cc.szakacs.aurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.szakacs.aurion.ui.theme.AurionColors

/** Schlanker Markdown-Renderer: Überschriften, Listen, **fett**, *kursiv*, `Code` und Codeblöcke. */
@Composable
fun MarkdownText(md: String, color: Color = AurionColors.TextHigh, modifier: Modifier = Modifier) {
    val refs = androidx.compose.runtime.remember(md) { sourceRefs(md) }
    val blocks = androidx.compose.runtime.remember(md) { splitBlocks(md) }
    Column(modifier) {
        blocks.forEach { (isCode, content) ->
            if (isCode) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Column(
                    Modifier
                        .padding(vertical = 6.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x55000000))
                ) {
                    // Code mit einem Tipp kopieren
                    Text(
                        "Kopieren",
                        color = AurionColors.Cyan, fontSize = 12.sp,
                        modifier = Modifier
                            .align(androidx.compose.ui.Alignment.End)
                            .clickable {
                                copy(ctx, content.trimEnd())
                                android.widget.Toast.makeText(ctx, "Code kopiert", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    Text(
                        content.trimEnd(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        color = AurionColors.Silver,
                        softWrap = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                    )
                }
            } else {
                content.trim('\n').lines().forEach { line ->
                    val t = line.trimEnd()
                    when {
                        t.isBlank() -> Text(" ", fontSize = 6.sp)
                        t.startsWith("#") -> Text(
                            inline(t.trimStart('#').trim(), refs),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = color, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                        Regex("^\\s*[-*•]\\s+").containsMatchIn(t) -> Text(
                            inline("•  " + t.replaceFirst(Regex("^\\s*[-*•]\\s+"), ""), refs),
                            style = MaterialTheme.typography.bodyLarge, color = color,
                            modifier = Modifier.padding(start = (if (t.startsWith("  ")) 16 else 4).dp, top = 2.dp)
                        )
                        Regex("^\\s*\\d+[.)]\\s+").containsMatchIn(t) -> Text(
                            inline(t.trim(), refs), style = MaterialTheme.typography.bodyLarge, color = color,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                        )
                        else -> Text(inline(t, refs), style = MaterialTheme.typography.bodyLarge, color = color)
                    }
                }
            }
        }
    }
}

private fun splitBlocks(md: String): List<Pair<Boolean, String>> {
    val out = ArrayList<Pair<Boolean, String>>()
    val parts = md.split("```")
    parts.forEachIndexed { i, p ->
        if (i % 2 == 1) out += true to p.substringAfter('\n', p) // Sprache in erster Zeile entfernen
        else if (p.isNotBlank()) out += false to p
    }
    return out
}

/** Quellenverweise "[1] [Titel](url)" eines Textes: Nummer -> Link */
internal fun sourceRefs(md: String): Map<String, String> =
    Regex("(?m)^\\s*\\[(\\d+)\\]\\s*\\[[^\\]]*\\]\\((https?://[^)\\s]+)\\)").findAll(md)
        .associate { it.groupValues[1] to it.groupValues[2] }

private val linkStyle = androidx.compose.ui.text.TextLinkStyles(
    style = SpanStyle(color = AurionColors.Cyan, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
)

private fun inline(s: String, refs: Map<String, String> = emptyMap()): AnnotatedString = buildAnnotatedString {
    var i = 0
    // Links zuerst: [Text](https://…), [1] -> Quelle, nackte URLs
    val re = Regex(
        "\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\)|\\[(\\d+)\\](?!\\()|(https?://[^\\s)]+)|" +
            "\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|\\*(?!\\s)(.+?)\\*|(?<![\\w/])_(?!\\s)(.+?)_(?!\\w)"
    )
    re.findAll(s).forEach { m ->
        append(s.substring(i, m.range.first))
        val g = m.groupValues
        when {
            g[2].isNotEmpty() ->
                withLink(androidx.compose.ui.text.LinkAnnotation.Url(g[2], linkStyle)) { append(g[1]) }
            g[3].isNotEmpty() -> {
                val url = refs[g[3]]
                if (url != null) withLink(androidx.compose.ui.text.LinkAnnotation.Url(url, linkStyle)) { append("[${g[3]}]") }
                else append(g.first())
            }
            g[4].isNotEmpty() ->
                withLink(androidx.compose.ui.text.LinkAnnotation.Url(g[4], linkStyle)) { append(g[4].removePrefix("https://").removePrefix("www.").take(40)) }
            g[5].isNotEmpty() || g[6].isNotEmpty() ->
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[5] + g[6]) }
            g[7].isNotEmpty() ->
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x40000000), color = AurionColors.Cyan)) { append(g[7]) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[8] + g[9]) }
        }
        i = m.range.last + 1
    }
    if (i < s.length) append(s.substring(i))
}
