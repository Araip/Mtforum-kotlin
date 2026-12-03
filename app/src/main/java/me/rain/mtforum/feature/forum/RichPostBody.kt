package me.rain.mtforum.feature.forum

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rain.mtforum.core.network.ContentParser
import me.rain.mtforum.core.network.PostAttachments
import me.rain.mtforum.core.network.PostBodyParser
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RichPostBody(
    html: String,
    onOpen: (String, String) -> Unit,
    compact: Boolean = false,
    images: List<String> = emptyList(),
    quoteDepth: Int = 0,
) {
    val sections = remember(html) { PostBodyParser.parse(html) }
    val context = LocalContext.current
    val safeOpen: (String, String) -> Unit = remember(onOpen, context) { { title: String, url: String ->
        if (url.startsWith("mailto:", ignoreCase = true) || url.startsWith("mqqwpa:", ignoreCase = true)) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        } else onOpen(title, url)
    } }
    val color = MiuixTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        sections.forEach { section ->
            val text = remember(section, safeOpen) { annotated(section.node, safeOpen) }
            val emojis = remember(section) { ContentParser.smileyUrls(section.node) }
            when (section.kind) {
                "image" -> PostImage(section.image!!, safeOpen, section.link)
                "code" -> PostCodeBlock(
                    code = PostBodyParser.codeText(section.node),
                    languageHint = section.node.attr("data-language").ifBlank {
                        section.node.attr("class").split(" ").firstOrNull { it.startsWith("language-") }
                            ?.removePrefix("language-")
                    },
                )
                "quote" -> {
                    val raw = ContentParser.clean(section.node.text())
                    val heading = Regex("""^回复\s+.{1,45}?\s+发表于\s+[^\s]+\s*[^\s]*""")
                        .find(raw)?.value
                        ?: section.node.selectFirst(".quote_title, .quoteauthor, .comiis_quote_user")
                            ?.text()?.trim()?.takeIf { it.isNotBlank() }
                    val preview = raw.removePrefix(heading.orEmpty()).trim()
                    val stroke = MiuixTheme.colorScheme.onSurface.copy(alpha = .32f)
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = .055f))
                            .drawBehind {
                                drawRect(
                                    stroke,
                                    topLeft = androidx.compose.ui.geometry.Offset.Zero,
                                    size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height),
                                )
                            }
                            .padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (!heading.isNullOrBlank()) BasicText(
                            heading,
                            style = TextStyle(fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        BasicText(
                            preview.ifBlank { raw }.take(1200),
                            style = TextStyle(fontSize = 13.sp, lineHeight = 19.sp,
                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = .75f)),
                            maxLines = 3,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
                "hide", "free" -> {
                    val raw = ContentParser.clean(section.node.text())
                    // After a reply the server returns the real body but keeps the
                    // lock container. A real body carries links, images or a sizeable
                    // amount of text; the prompt itself is a short sentence.
                    val hasBody = raw.length > 80 ||
                        section.node.selectFirst("a[href], img") != null
                    val notice = when {
                        section.kind != "hide" || hasBody -> null
                        ("回复" in raw || "登录" in raw || "购买" in raw) &&
                            ("隐藏" in raw || "可见" in raw) -> when {
                            "回复" in raw -> "回复后可见"
                            "登录" in raw -> "登录后可见"
                            else -> "购买后可见"
                        }
                        else -> null
                    }
                    // Strip the lock classes before the body is parsed again, so an
                    // unlocked block cannot be classified as hidden a second time and
                    // its links are rendered exactly like normal post text.
                    val inner = remember(section) {
                        section.node.clone().also { clone ->
                            clone.removeAttr("data-hide")
                            clone.classNames()
                                .filter { it.contains("hide", true) || it.contains("locked", true) }
                                .forEach { clone.removeClass(it) }
                        }.html()
                    }
                    Column(
                        Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (notice != null) {
                            BasicText(
                                notice,
                                style = TextStyle(
                                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                ),
                            )
                        } else {
                            RichPostBody(
                                inner, safeOpen,
                                compact = true, quoteDepth = quoteDepth,
                            )
                        }
                    }
                }
                "attachment" -> PostAttachmentCard(section.node, section.link, safeOpen)
                "divider" -> Spacer(Modifier.fillMaxWidth().height(1.dp)
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = .15f)))
                "media" -> PostMedia(section.image.orEmpty(), section.node.normalName(), safeOpen)
                "table" -> PostTable(section.node, safeOpen)
                else ->
                    SelectionContainer {
                        LinkText(
                            text = text,
                            emojis = emojis,
                            modifier = Modifier.fillMaxWidth(),
                            style =
                                TextStyle(
                                    fontSize = if (compact) 14.sp else 16.sp,
                                    lineHeight = if (compact) 21.sp else 27.sp,
                                    color = color,
                                    textAlign = section.align.toTextAlign(),
                                ),
                            onOpen = safeOpen,
                        )
                    }
            }
        }
        val inlineImages = sections.flatMap { block ->
            listOfNotNull(block.image) + block.node.select("img").mapNotNull { ContentParser.imageUrl(it) }
        }.toSet()
        images.distinct().filterNot { it in inlineImages || PostAttachments.isFileIconUrl(it) }
            .forEach { PostImage(it, safeOpen) }
    }
}

private fun String?.toTextAlign(): TextAlign =
    when (this) {
        "center" -> TextAlign.Center
        "right" -> TextAlign.End
        else -> TextAlign.Start
    }

@Composable
internal fun LinkText(
    text: AnnotatedString,
    emojis: List<String>,
    modifier: Modifier = Modifier,
    style: TextStyle,
    onOpen: (String, String) -> Unit,
) {
    val emojiSize: TextUnit = (style.fontSize.value * 1.17f).sp
    val inline =
        remember(emojis, emojiSize) {
            if (emojis.isEmpty()) emptyMap()
            else
                emojis.distinct().associateWith { url ->
                    InlineTextContent(Placeholder(emojiSize, emojiSize, PlaceholderVerticalAlign.Center)) {
                        coil.compose.SubcomposeAsyncImage(
                            model = url,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
        }
    // Compose's built-in link taps are unreliable inside SelectionContainer, which is
    // exactly how post bodies are rendered here. Resolve the tap against the laid-out
    // text instead, so every run marked as a link is genuinely clickable.
    val links = remember(text) {
        text.getLinkAnnotations(0, text.length).mapNotNull { range ->
            val url = (range.item as? LinkAnnotation.Clickable)?.tag ?: return@mapNotNull null
            TextLink(range.start, range.end, url, text.text.substring(range.start, range.end))
        }
    }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val currentOpen by rememberUpdatedState(onOpen)
    val tap =
        if (links.isEmpty()) Modifier
        else Modifier.pointerInput(links) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var up: PointerInputChange? = null
                // The body lives inside a SelectionContainer, which can consume the
                // up event and make waitForUpOrCancellation() bail out without a
                // word. Track the release ourselves so a tap is never swallowed.
                while (up == null) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.changedToUp()) up = change
                    else if (!change.pressed) break
                }
                val release = up ?: return@awaitEachGesture
                if ((release.position - down.position).getDistance() >
                    viewConfiguration.touchSlop * 1.4f
                ) return@awaitEachGesture
                val result = layout ?: return@awaitEachGesture
                val offset = result.getOffsetForPosition(release.position)
                val hit = links.firstOrNull { offset >= it.start && offset < it.end }
                if (hit != null) currentOpen(hit.label.ifBlank { "链接" }, hit.url)
            }
        }
    BasicText(
        text = text,
        modifier = modifier.then(tap),
        style = style,
        inlineContent = inline,
        onTextLayout = { layout = it },
    )
}

private data class TextLink(val start: Int, val end: Int, val url: String, val label: String)

/** Post links must look like links even when the author set a custom colour. */
private val LinkStyle = SpanStyle(
    color = Color(0xFF3D8BFF),
    textDecoration = TextDecoration.Underline,
)

@Composable
private fun PostImage(url: String, onOpen: (String, String) -> Unit, linkedUrl: String? = null) {
    if (!me.rain.mtforum.core.ui.LocalShowImages.current) return
    coil.compose.SubcomposeAsyncImage(
        model = url,
        contentDescription = "帖子图片",
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 480.dp)
            .clip(RoundedCornerShape(10.dp)).clickable { onOpen(if (linkedUrl != null) "链接" else "图片", linkedUrl ?: url) },
        contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
        loading = { top.yukonga.miuix.kmp.basic.Text("图片加载中…", Modifier.padding(12.dp)) },
        error = { top.yukonga.miuix.kmp.basic.Text("图片加载失败，点击查看", Modifier.padding(12.dp)) },
    )
}

internal fun annotated(node: Node, onOpen: (String, String) -> Unit): AnnotatedString =
    buildAnnotatedString {
        fun line() {
            val current = toAnnotatedString().text
            if (current.isNotEmpty() && !current.endsWith("\n\n")) append('\n')
        }
        fun walk(n: Node) {
            if (n is TextNode) {
                val value = n.wholeText.replace('\u00a0', ' ').replace(Regex("[ \t\r\n]+"), " ")
                val current = toAnnotatedString().text
                append(if (current.isEmpty() || current.last() == '\n' || current.last() == ' ') value.trimStart() else value)
                return
            }
            if (n !is Element) return
            val tag = n.tagName()
            if (tag in listOf("script", "style")) return
            if (tag == "img") {
                if (ContentParser.isAvatarImage(n)) return
                if (ContentParser.isSmileyImage(n)) {
                    ContentParser.imageUrl(n)?.let { appendInlineContent(it, "\uFFFC") }
                }
                return
            }
            if (tag == "br") {
                line()
                return
            }
            val link = if (tag == "a") {
                val href = n.attr("href")
                if (href.startsWith("mailto:", true) && href.length <= 260 ||
                    href.startsWith("mqqwpa:", true) && href.length <= 260) href
                else ContentParser.absolute(href)
            } else null
            val span = spanStyleOf(n)
            if (link != null)
                pushLink(
                    // The tap is resolved by LinkText against the text layout, so the
                    // annotation only carries the destination and the blue style.
                    LinkAnnotation.Clickable(
                        tag = link,
                        styles = TextLinkStyles(LinkStyle),
                        linkInteractionListener = null,
                    )
                )
            if (span != null) pushStyle(span)
            // Push the link style last so an author colour inside <a> cannot hide it.
            if (link != null) pushStyle(LinkStyle)
            if (tag == "li") append("• ")
            n.childNodes().forEach(::walk)
            if (link != null) pop()
            if (span != null) pop()
            if (link != null) pop()
            if (tag in listOf("p", "li", "div")) line()
        }
        walk(node)
    }.let { value ->
        val start = value.text.indexOfFirst { !it.isWhitespace() }
        if (start < 0) AnnotatedString("")
        else value.subSequence(start, value.text.indexOfLast { !it.isWhitespace() } + 1)
    }.linkify()

/**
 * Discuz only emits `<a>` for a URL when the poster used the `[url]` tag or the
 * board still has auto-linking enabled. Pasted addresses therefore reach the
 * body as ordinary text: no colour, nothing to tap. Detect them here so every
 * visible address looks and behaves like a link.
 */
private val bareUrl = Regex(
    """(?i)(?<![A-Za-z0-9_/@.])(?:(?:https?://)|(?:www\.))[^\s<>"'“”‘’\u3000，。；：！？、（）【】《》「」\[\]]+"""
)

private const val UrlTail = ".,;:!?)]}>'\"、。"

private fun AnnotatedString.linkify(): AnnotatedString {
    if (text.isEmpty()) return this
    val taken = getLinkAnnotations(0, length).map { it.start until it.end }
    val builder = AnnotatedString.Builder(this)
    var changed = false
    bareUrl.findAll(text).forEach { match ->
        var start = match.range.first
        var end = match.range.last + 1
        while (end > start && text[end - 1] in UrlTail) end--
        if (end - start < 8) return@forEach
        // Never stack a second annotation on text that is already a real <a>.
        if (taken.any { start <= it.last && end > it.first }) return@forEach
        val label = text.substring(start, end)
        val url = if (label.startsWith("www.", ignoreCase = true)) "https://$label" else label
        builder.addLink(
            LinkAnnotation.Clickable(
                tag = url,
                styles = TextLinkStyles(LinkStyle),
                linkInteractionListener = null,
            ),
            start,
            end,
        )
        builder.addStyle(LinkStyle, start, end)
        changed = true
    }
    return if (changed) builder.toAnnotatedString() else this
}

/** Maps the inline tags and CSS emitted by Discuz onto Compose text spans. */
private fun spanStyleOf(element: Element): SpanStyle? {
    val base = when (element.normalName()) {
        "b", "strong", "h1", "h2", "h3", "h4" -> SpanStyle(fontWeight = FontWeight.SemiBold)
        "code" -> SpanStyle(fontFamily = FontFamily.Monospace)
        "i", "em" -> SpanStyle(fontStyle = FontStyle.Italic)
        "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
        "s", "del", "strike" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        else -> null
    }
    val style = element.attr("style")
    val foreground = parseColor(element.attr("color")) ?: cssColor(style, "color")
    val background = parseColor(element.attr("bgcolor")) ?: cssColor(style, "background-color")
        ?: cssColor(style, "background")
    val size = element.attr("size").toIntOrNull()?.takeIf { it in 1..7 }?.let(::fontSizeFor)
        ?: cssFontSize(style)
    val fontName = element.attr("face").ifBlank { cssValue(style, "font-family").orEmpty() }
    val font = when {
        fontName.contains("mono", true) || fontName.contains("courier", true) -> FontFamily.Monospace
        fontName.contains("serif", true) || fontName.contains("宋体", true) -> FontFamily.Serif
        fontName.contains("sans", true) || fontName.contains("黑体", true) || fontName.contains("微软雅黑", true) -> FontFamily.SansSerif
        else -> null
    }
    if (foreground == null && background == null && size == null && font == null) return base
    val extra = SpanStyle(
        color = foreground ?: Color.Unspecified,
        background = background ?: Color.Unspecified,
        fontSize = size ?: TextUnit.Unspecified,
        fontFamily = font,
    )
    return base?.merge(extra) ?: extra
}

private fun parseColor(raw: String): Color? {
    val value = raw.trim()
    val rgb = Regex("""rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*(0?\.\d+|1(?:\.0+)?))?\s*\)""", RegexOption.IGNORE_CASE).matchEntire(value)
    if (rgb != null) {
        val parts = rgb.groupValues
        val alpha = parts.getOrNull(4).orEmpty().toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
        return Color(parts[1].toInt().coerceIn(0, 255) / 255f,
            parts[2].toInt().coerceIn(0, 255) / 255f,
            parts[3].toInt().coerceIn(0, 255) / 255f, alpha)
    }
    if (!value.matches(Regex("""#[0-9a-fA-F]{3,8}|[a-zA-Z]{2,24}"""))) return null
    return runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrNull()
}

private fun cssValue(style: String, key: String): String? =
    Regex("""(?:^|;)\s*${Regex.escape(key)}\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
        .find(style)?.groupValues?.get(1)?.trim()?.trim('\'', '"')

private fun cssColor(style: String, key: String): Color? = cssValue(style, key)?.let(::parseColor)

private fun cssFontSize(style: String): TextUnit? {
    val raw = cssValue(style, "font-size") ?: return null
    val px = raw.removeSuffix("px").removeSuffix("pt").trim().toFloatOrNull() ?: return null
    return px.takeIf { it in 8f..48f }?.sp
}

private fun fontSizeFor(level: Int): TextUnit = when (level) {
    1 -> 12.sp
    2 -> 14.sp
    3 -> 16.sp
    4 -> 18.sp
    5 -> 24.sp
    6 -> 32.sp
    else -> 40.sp
}
