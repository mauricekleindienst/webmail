package io.github.mauricekleindienst.bulwark.ui.compose

import io.github.mauricekleindienst.bulwark.data.jmap.EmailAddress
import io.github.mauricekleindienst.bulwark.data.jmap.EmailDetail
import io.github.mauricekleindienst.bulwark.ui.longDate
import io.github.mauricekleindienst.bulwark.ui.mail.ReplyMode

/** What the composer opens with. */
data class ComposeDraft(
    val to: String = "",
    val cc: String = "",
    val subject: String = "",
    val body: String = "",
    val inReplyTo: List<String> = emptyList(),
    val references: List<String> = emptyList(),
) {
    companion object {
        private val REPLY_PREFIX = Regex("^(re|aw|sv|antw)\\s*:\\s*", RegexOption.IGNORE_CASE)
        private val FORWARD_PREFIX = Regex("^(fwd?|wg)\\s*:\\s*", RegexOption.IGNORE_CASE)

        /**
         * Builds a reply/forward. [ownAddresses] are left out of Reply all, so
         * the user does not write to themselves.
         */
        fun from(source: EmailDetail, mode: ReplyMode, ownAddresses: Set<String>): ComposeDraft {
            val s = source.summary
            val own = ownAddresses.map { it.lowercase() }.toSet()
            fun List<EmailAddress>.text() = joinToString(", ") { it.formatted }
            val quotedText = (source.textBody ?: source.htmlBody?.let(::stripHtml).orEmpty()).trimEnd()
            val sender = s.from.firstOrNull()?.formatted.orEmpty()

            return when (mode) {
                ReplyMode.FORWARD -> ComposeDraft(
                    subject = if (FORWARD_PREFIX.containsMatchIn(s.subject)) s.subject else "Fwd: ${s.subject}",
                    body = buildString {
                        append("\n\n---------- Forwarded message ----------\n")
                        append("From: $sender\n")
                        append("Date: ${longDate(s.receivedAt)}\n")
                        append("Subject: ${s.subject}\n")
                        if (source.to.isNotEmpty()) append("To: ${source.to.text()}\n")
                        append("\n").append(quotedText)
                    },
                )
                ReplyMode.REPLY, ReplyMode.REPLY_ALL -> {
                    val primary = source.replyTo.ifEmpty { s.from }
                    val to = if (mode == ReplyMode.REPLY_ALL) {
                        (primary + source.to).distinctBy { it.email.lowercase() }
                            .filter { it.email.lowercase() !in own }
                            .ifEmpty { primary }
                    } else primary
                    val cc = if (mode == ReplyMode.REPLY_ALL) {
                        source.cc.filter { c -> c.email.lowercase() !in own && to.none { it.email.equals(c.email, true) } }
                    } else emptyList()
                    ComposeDraft(
                        to = to.text(),
                        cc = cc.text(),
                        subject = if (REPLY_PREFIX.containsMatchIn(s.subject)) s.subject else "Re: ${s.subject}",
                        body = "\n\n" + "On ${longDate(s.receivedAt)}, $sender wrote:\n" +
                            quotedText.lines().joinToString("\n") { "> $it" },
                        inReplyTo = source.messageId,
                        references = source.references + source.messageId,
                    )
                }
            }
        }

        /** Parses a `mailto:` URI (RFC 6068) into a draft. */
        fun fromMailto(uri: String): ComposeDraft {
            val rest = uri.removePrefix("mailto:")
            val (addr, query) = rest.split('?', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val params = query.split('&').filter { '=' in it }.associate {
                val (k, v) = it.split('=', limit = 2)
                k.lowercase() to java.net.URLDecoder.decode(v, "UTF-8")
            }
            val to = listOf(java.net.URLDecoder.decode(addr, "UTF-8"), params["to"].orEmpty())
                .filter { it.isNotBlank() }.joinToString(", ")
            return ComposeDraft(to = to, cc = params["cc"].orEmpty(), subject = params["subject"].orEmpty(), body = params["body"].orEmpty())
        }

        fun stripHtml(html: String): String = html
            .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</tr>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&amp;", "&")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
