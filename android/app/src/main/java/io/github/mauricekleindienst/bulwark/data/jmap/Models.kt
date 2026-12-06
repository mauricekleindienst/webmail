package io.github.mauricekleindienst.bulwark.data.jmap

/** The parts of a JMAP Session object (RFC 8620 §2) this app needs. */
data class JmapSession(
    val username: String,
    val apiUrl: String,
    val downloadUrl: String,
    val uploadUrl: String,
    val eventSourceUrl: String?,
    val mailAccountId: String,
    val submissionAccountId: String?,
)

data class Mailbox(
    val id: String,
    val name: String,
    val role: String?,
    val parentId: String?,
    val sortOrder: Int,
    val totalEmails: Int,
    val unreadEmails: Int,
)

data class EmailAddress(val name: String?, val email: String) {
    val display: String get() = name?.takeIf { it.isNotBlank() } ?: email

    /** RFC 5322 style, e.g. `Ada Lovelace <ada@example.com>`. */
    val formatted: String get() = if (name.isNullOrBlank()) email else "$name <$email>"
}

data class EmailSummary(
    val id: String,
    val threadId: String,
    val mailboxIds: Set<String>,
    val keywords: Set<String>,
    val from: List<EmailAddress>,
    val subject: String,
    val preview: String,
    val receivedAt: String,
    val hasAttachment: Boolean,
) {
    val isSeen: Boolean get() = "\$seen" in keywords
    val isFlagged: Boolean get() = "\$flagged" in keywords
}

data class Attachment(
    val blobId: String,
    val name: String?,
    val type: String,
    val size: Long,
)

data class EmailDetail(
    val summary: EmailSummary,
    val to: List<EmailAddress>,
    val cc: List<EmailAddress>,
    val replyTo: List<EmailAddress>,
    val messageId: List<String>,
    val references: List<String>,
    val htmlBody: String?,
    val textBody: String?,
    val attachments: List<Attachment>,
)

data class Identity(
    val id: String,
    val name: String,
    val email: String,
)

data class EmailPage(
    val emails: List<EmailSummary>,
    val total: Int?,
    val position: Int,
)

/** What the composer hands to [JmapClient.send]. */
data class OutgoingEmail(
    val identity: Identity,
    val to: List<EmailAddress>,
    val cc: List<EmailAddress> = emptyList(),
    val bcc: List<EmailAddress> = emptyList(),
    val subject: String,
    val body: String,
    val inReplyTo: List<String> = emptyList(),
    val references: List<String> = emptyList(),
)

class JmapException(message: String, cause: Throwable? = null) : Exception(message, cause)
