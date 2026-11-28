package io.github.fl0rek.pinapp.data

/** Turns shared text or links into a note. */
object SharedText {
    private const val MAX_CHARS = 20_000
    private val URL = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

    fun firstUrl(text: String): String? = URL.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', ':')

    fun toDraft(text: String, subject: String?): ItemDraft? {
        val body = text.trim()
        val title = subject?.trim().orEmpty()
        if (body.isEmpty() && title.isEmpty()) return null

        val url = firstUrl(body)
        // A bare link: the note is the link, titled with whatever the sender called it.
        val remainder = if (url != null && body == url) "" else body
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
