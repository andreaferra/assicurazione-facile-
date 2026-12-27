package it.andrea.polizzalinear

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** Trasforma il corpo della mail in testo leggibile ed estrae le frasi importanti. */
object MailText {
    private val important = Regex(
        "scaden|scade |rinnov|pagament|pagare|entro il|sospe|disdett|recesso|sinistro|quietanza|sollecito|" +
            "\\d{1,2}[/.]\\d{1,2}[/.]\\d{4}|€|\\beuro\\b",
        RegexOption.IGNORE_CASE,
    )

    private val entities = mapOf(
        "nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "euro" to "€", "agrave" to "à", "egrave" to "è", "eacute" to "é", "igrave" to "ì",
        "ograve" to "ò", "ugrave" to "ù", "Agrave" to "À", "Egrave" to "È", "rsquo" to "’",
        "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "ndash" to "–", "mdash" to "—",
        "hellip" to "…", "middot" to "·", "bull" to "•", "copy" to "©", "reg" to "®",
        "laquo" to "«", "raquo" to "»", "deg" to "°",
        "zwnj" to "", "zwj" to "", "shy" to "",
    )

    fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1252"))
    }

    fun fromHtml(html: String): String {
        val withoutMarkup = html
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<(style|script|head|title)\\b.*?</\\1\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("<(br|/p|/div|/tr|/li|/h[1-6])\\b[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]*>"), " ")
        return Regex("&(#x[0-9a-fA-F]{1,6}|#\\d{1,7}|[a-zA-Z]+);").replace(withoutMarkup) { match ->
            val code = match.groupValues[1]
            val number = when {
                code.startsWith("#x") -> code.drop(2).toInt(16)
                code.startsWith("#") -> code.drop(1).toInt()
                else -> null
            }
            when {
                number == null -> entities[code] ?: match.value
                Character.isValidCodePoint(number) -> String(Character.toChars(number))
                else -> ""
            }
        }
    }

    fun tidy(text: String): String = text
        .replace(Regex("[\\u200B-\\u200D\\u034F\\u00AD\\uFEFF]"), "")
        .replace("\r", "")
        .replace(Regex("[ \\t\\u00A0]+"), " ")
        .replace(Regex(" ?\n ?"), "\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    private val facts = Regex(
        "\\b\\d{1,2}[/.]\\d{1,2}[/.]\\d{4}\\b|(?:€|\\beuro)\\s?\\d[\\d.]*(?:,\\d{2})?|\\b\\d[\\d.]*(?:,\\d{2})?\\s?(?:€|euro\\b)",
        RegexOption.IGNORE_CASE,
    )

    /** Posizioni di date e importi, da mettere in risalto. */
    fun factRanges(text: String): List<IntRange> = facts.findAll(text).map { it.range }.toList()

    /** Al massimo tre frasi con scadenze, date, importi e simili. */
    fun highlights(text: String): List<String> =
        text.split(Regex("\n+|(?<=[.!?])\\s+(?=\\p{Lu})"))
            .map { it.trim() }
            .filter { it.length in 8..300 && important.containsMatchIn(it) }
            .distinct()
            .take(3)
}
