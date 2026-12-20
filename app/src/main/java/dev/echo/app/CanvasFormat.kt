package dev.echo.app

internal const val CANVAS_LIMIT = 65536

internal fun canvasPrompt(spec: String, idea: String): String =
    if (idea.isBlank()) spec else "Design idea: ${idea.trim()}\n\n$spec"

internal fun pastedCanvas(text: String): String {
    val source = text.trim().replace("\r\n", "\n")
    val first = source.substringBefore('\n').trimEnd().lowercase()
    return if (first in setOf("```html", "```") && source.endsWith("\n```")) {
        source.substringAfter('\n').removeSuffix("```").trim()
    } else source
}

private val accentReference = Regex("""\b(?i:var)\(\s*--accent\s*[,)]""")

internal fun canvasNeedsArtwork(document: String): Boolean =
    listOf("title", "artist", "artwork").any { "data-echo=\"$it\"" in document } ||
        accentReference.containsMatchIn(document)

private const val header = "<!-- Echo Canvas v1 -->"
private val opening = Regex("""<(div|span)(?: +class="([a-zA-Z0-9_ -]{1,160})")?\s*>""")
private val token = Regex("""\{\{(time|date|battery|charging|title|artist|artwork)\}\}""")

// Reconstruct a new document from the small v1 grammar. Never load a picked URL or raw HTML.
internal fun canvasDocument(source: String): String {
    require(source.toByteArray().size <= CANVAS_LIMIT) { "File exceeds 64 KiB." }
    val html = source.removePrefix("\uFEFF").trim()
    require(html.startsWith(header)) { "Start with $header" }
    val fragment = html.drop(header.length).trimStart()
    require(fragment.startsWith("<style>") && "</style>" in fragment) { "Add one <style> block after the header." }
    val css = fragment.substringAfter("<style>").substringBefore("</style>")
    require(css.none { it in "<>\\\u0000" } && "/*" !in css &&
        !Regex("""(?i)(?:url|image-set)\s*\(|@(?!media\b|keyframes\b)|\{\{[a-z]""").containsMatchIn(css)) {
        "Use local CSS only, no URLs, comments or unsupported at-rules."
    }
    val body = fragment.substringAfter("</style>").trim()
    val stack = ArrayDeque<String>()
    var nodes = 0
    var i = 0
    val safe = StringBuilder()
    while (i < body.length) {
        if (body[i] == '<') {
            val end = body.indexOf('>', i)
            require(end >= 0) { "Unclosed tag." }
            val tag = body.substring(i, end + 1)
            if (tag.startsWith("</")) {
                require(stack.isNotEmpty() && tag == "</${stack.removeLast()}>") { "Check closing tags." }
                safe.append(tag)
            } else {
                val match = opening.matchEntire(tag) ?: throw IllegalArgumentException("Use only div/span with optional double-quoted class.")
                val (name, classes) = match.destructured
                stack.addLast(name)
                nodes++
                safe.append("<$name class=\"$classes\">")
            }
            i = end + 1
        } else {
            val end = body.indexOf('<', i).let { if (it < 0) body.length else it }
            val text = body.substring(i, end)
            require(text.isBlank() || stack.isNotEmpty()) { "Place text inside a div or span." }
            val literal = token.replace(text, "")
            require("{{" !in literal && "}}" !in literal) { "Unknown live field. Check the AI prompt." }
            safe.append(token.replace(text.replace("&", "&amp;").replace(">", "&gt;")) {
                nodes++
                val field = it.groupValues[1]
                if (field == "artwork") "<img data-echo=\"artwork\" hidden>" else "<span data-echo=\"$field\"></span>"
            })
            i = end
        }
        require(nodes <= 120 && stack.size <= 12) { "Use at most 120 elements including fields and 12 levels." }
    }
    require(nodes > 0 && stack.isEmpty()) { "Check for missing layout or closing tags." }
    return """<!doctype html><html><head><meta charset="utf-8">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>:root{--accent:#ffcfaa}body{margin:0;background:black;color:white;overflow:hidden}*{box-sizing:border-box;pointer-events:none;user-select:none}[hidden]{display:none!important}</style>
        <style>$css</style></head><body>$safe</body></html>"""
}
