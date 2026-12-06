package io.github.mauricekleindienst.bulwark.data.jmap

import io.github.mauricekleindienst.bulwark.ui.compose.ComposeDraft
import io.github.mauricekleindienst.bulwark.ui.mail.ReplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeDraftTest {
    private val source = EmailDetail(
        summary = EmailSummary(
            id = "1", threadId = "t", mailboxIds = emptySet(), keywords = emptySet(),
            from = listOf(EmailAddress("Bob", "bob@x.y")),
            subject = "Plan", preview = "", receivedAt = "2026-01-01T10:00:00Z", hasAttachment = false,
        ),
        to = listOf(EmailAddress("Ada", "ada@me.com"), EmailAddress(null, "carol@x.y")),
        cc = listOf(EmailAddress(null, "dan@x.y"), EmailAddress(null, "ADA@me.com")),
        replyTo = emptyList(),
        messageId = listOf("m1@x.y"),
        references = listOf("m0@x.y"),
        htmlBody = null,
        textBody = "line one\nline two",
        attachments = emptyList(),
    )

    @Test
    fun `reply goes to sender and threads`() {
        val d = ComposeDraft.from(source, ReplyMode.REPLY, setOf("ada@me.com"))
        assertEquals("Bob <bob@x.y>", d.to)
        assertEquals("", d.cc)
        assertEquals("Re: Plan", d.subject)
        assertEquals(listOf("m1@x.y"), d.inReplyTo)
        assertEquals(listOf("m0@x.y", "m1@x.y"), d.references)
        assertTrue(d.body.contains("> line two"))
    }

    @Test
    fun `reply all leaves out own address`() {
        val d = ComposeDraft.from(source, ReplyMode.REPLY_ALL, setOf("ada@me.com"))
        assertEquals("Bob <bob@x.y>, carol@x.y", d.to)
        assertEquals("dan@x.y", d.cc)
    }

    @Test
    fun `existing prefixes are not doubled`() {
        val re = source.copy(summary = source.summary.copy(subject = "AW: Plan"))
        assertEquals("AW: Plan", ComposeDraft.from(re, ReplyMode.REPLY, emptySet()).subject)
        assertEquals("Fwd: Plan", ComposeDraft.from(source, ReplyMode.FORWARD, emptySet()).subject)
    }

    @Test
    fun `mailto parsing`() {
        val d = ComposeDraft.fromMailto("mailto:a@b.c?subject=Hallo%20Welt&cc=d@e.f&body=x")
        assertEquals("a@b.c", d.to)
        assertEquals("d@e.f", d.cc)
        assertEquals("Hallo Welt", d.subject)
        assertEquals("x", d.body)
    }

    @Test
    fun `html is stripped for quoting`() {
        assertEquals("a\nb & c", ComposeDraft.stripHtml("<p>a</p><style>x{}</style>b &amp; c"))
    }
}
