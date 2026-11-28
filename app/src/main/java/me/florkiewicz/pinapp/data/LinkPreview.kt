package me.florkiewicz.pinapp.data

import java.net.URI

/** Reads the title and preview picture a web page advertises about itself. */
object LinkPreview {
    data class Meta(val title: String?, val image: String?)

    private val META = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("""([a-zA-Z_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val TITLE = Regex("""<title[^>]*>([^<]*)</title>""", RegexOption.IGNORE_CASE)
    private val ENTITY = Regex("""&(#x?[0-9a-fA-F]+|[a-zA-Z]+);""")
    private val NAMED = mapOf("amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ")

    private val IMAGE_KEYS = listOf("og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src")
    private val TITLE_KEYS = listOf("og:title", "twitter:title")

    /** [html] is the start of the page at [pageUrl]; the image comes back as an absolute URL. */
    fun parse(html: String, pageUrl: String): Meta {
        val tags = HashMap<String, String>()
        for (match in META.findAll(html)) {
            val attributes = ATTRIBUTE.findAll(match.value).associate {
                it.groupValues[1].lowercase() to (it.groups[2]?.value ?: it.groups[3]?.value.orEmpty())
            }
            val key = (attributes["property"] ?: attributes["name"])?.lowercase() ?: continue
            val content = attributes["content"]?.takeIf { it.isNotBlank() } ?: continue
            tags.putIfAbsent(key, unescape(content).trim())
        }
        val title = TITLE_KEYS.firstNotNullOfOrNull { tags[it] }
            ?: TITLE.find(html)?.groupValues?.get(1)?.let { unescape(it).trim() }?.takeIf { it.isNotEmpty() }
        val image = IMAGE_KEYS.firstNotNullOfOrNull { tags[it] }?.let { resolve(pageUrl, it) }
        return Meta(title, image)
    }

    private fun resolve(base: String, link: String): String? =
        runCatching { URI(base).resolve(link.replace(" ", "%20")).toString() }.getOrNull()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    fun unescape(text: String): String = ENTITY.replace(text) { match ->
        val code = match.groupValues[1]
        when {
            code.startsWith("#x") || code.startsWith("#X") -> code.drop(2).toIntOrNull(16)?.let(::codePoint)
            code.startsWith("#") -> code.drop(1).toIntOrNull()?.let(::codePoint)
            else -> NAMED[code.lowercase()]
        } ?: match.value
    }

    private fun codePoint(value: Int): String? =
        if (Character.isValidCodePoint(value)) String(Character.toChars(value)) else null
}
