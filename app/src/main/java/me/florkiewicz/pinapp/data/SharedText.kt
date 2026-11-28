package me.florkiewicz.pinapp.data

/** Turns shared text or links into a note. */
object SharedText {
    private const val MAX_CHARS = 20_000
    // Some apps share links with a single slash after the scheme ("https:/pin.it/…").
    private val URL = Regex("""https?:/{1,2}[^\s<>"/][^\s<>"]*""", RegexOption.IGNORE_CASE)
    private val SCHEME = Regex("""^(https?):/{1,2}""", RegexOption.IGNORE_CASE)

    private fun find(text: String): String? = URL.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', ':')

    /** The first web link in [text], tidied into a proper URL. */
    fun firstUrl(text: String): String? = find(text)?.let { raw ->
        SCHEME.replace(raw) { "${it.groupValues[1].lowercase()}://" }
    }

    fun toDraft(text: String, subject: String?): ItemDraft? {
        val body = text.trim()
        val title = subject?.trim().orEmpty()
        if (body.isEmpty() && title.isEmpty()) return null

        val url = firstUrl(body)
        // The link is kept separately, so what remains is whatever was said about it.
        val remainder = URL.find(body)?.let { body.replace(it.value, " ").replace(Regex("""[ \t]{2,}"""), " ").trim() } ?: body
        return ItemDraft(
            type = ItemType.NOTE,
            title = if (title == remainder) "" else title.take(200),
            text = remainder.take(MAX_CHARS),
            url = url,
            color = if (url != null) LINK_COLOR else 0,
        )
    }

    /** Index into the note palette used for links, so they read differently from plain notes. */
    const val LINK_COLOR = 2

    fun host(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")
}
