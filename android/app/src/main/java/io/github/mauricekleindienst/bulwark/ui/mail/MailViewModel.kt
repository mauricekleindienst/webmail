package io.github.mauricekleindienst.bulwark.ui.mail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mauricekleindienst.bulwark.data.jmap.EmailDetail
import io.github.mauricekleindienst.bulwark.data.jmap.EmailSummary
import io.github.mauricekleindienst.bulwark.data.jmap.Identity
import io.github.mauricekleindienst.bulwark.data.jmap.JmapClient
import io.github.mauricekleindienst.bulwark.data.jmap.Mailbox
import io.github.mauricekleindienst.bulwark.data.jmap.OutgoingEmail
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Mailbox roles in the order the web sidebar shows them (RFC 8621 §2). */
private val ROLE_ORDER = listOf("inbox", "drafts", "sent", "archive", "junk", "trash")

data class MailState(
    val mailboxes: List<Mailbox> = emptyList(),
    val selectedMailboxId: String? = null,
    val emails: List<EmailSummary> = emptyList(),
    val total: Int? = null,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val search: String = "",
    val error: String? = null,
) {
    val selectedMailbox: Mailbox? get() = mailboxes.firstOrNull { it.id == selectedMailboxId }
    val canLoadMore: Boolean get() = total == null || emails.size < total
    fun byRole(role: String): Mailbox? = mailboxes.firstOrNull { it.role == role }
}

data class DetailState(
    val loading: Boolean = true,
    val email: EmailDetail? = null,
    val error: String? = null,
)

class MailViewModel(private val client: JmapClient) : ViewModel() {
    private val _state = MutableStateFlow(MailState())
    val state: StateFlow<MailState> = _state.asStateFlow()

    private val _detail = MutableStateFlow(DetailState())
    val detail: StateFlow<DetailState> = _detail.asStateFlow()

    private val _identities = MutableStateFlow<List<Identity>>(emptyList())
    val identities: StateFlow<List<Identity>> = _identities.asStateFlow()

    private var listJob: Job? = null

    init {
        refreshAll()
        viewModelScope.launch { runCatching { _identities.value = client.identities() } }
    }

    fun refreshAll() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { client.mailboxes() }
                .onSuccess { boxes ->
                    val sorted = sortMailboxes(boxes)
                    _state.update { s ->
                        s.copy(
                            mailboxes = sorted,
                            selectedMailboxId = s.selectedMailboxId?.takeIf { id -> sorted.any { it.id == id } }
                                ?: sorted.firstOrNull { it.role == "inbox" }?.id
                                ?: sorted.firstOrNull()?.id,
                        )
                    }
                    loadEmails(reset = true)
                }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.message) } }
        }
    }

    fun selectMailbox(id: String) {
        _state.update { it.copy(selectedMailboxId = id, emails = emptyList(), total = null, search = "") }
        loadEmails(reset = true)
    }

    fun search(query: String) {
        _state.update { it.copy(search = query, emails = emptyList(), total = null) }
        loadEmails(reset = true)
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.loadingMore || !s.canLoadMore) return
        loadEmails(reset = false)
    }

    private fun loadEmails(reset: Boolean) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            val s = _state.value
            _state.update { if (reset) it.copy(loading = true, error = null) else it.copy(loadingMore = true) }
            // A search runs across all mailboxes, like the web client's default scope.
            val mailboxId = if (s.search.isBlank()) s.selectedMailboxId else null
            runCatching { client.emails(mailboxId, position = if (reset) 0 else s.emails.size, search = s.search) }
                .onSuccess { page ->
                    _state.update {
                        val merged = if (reset) page.emails else (it.emails + page.emails).distinctBy { e -> e.id }
                        it.copy(emails = merged, total = page.total, loading = false, loadingMore = false)
                    }
                }
                .onFailure { e -> _state.update { it.copy(loading = false, loadingMore = false, error = e.message) } }
        }
    }

    fun openEmail(id: String) {
        _detail.value = DetailState(loading = true)
        viewModelScope.launch {
            runCatching { client.email(id) }
                .onSuccess { email ->
                    _detail.value = DetailState(loading = false, email = email)
                    if (!email.summary.isSeen) setSeen(email.summary, true)
                }
                .onFailure { e -> _detail.value = DetailState(loading = false, error = e.message) }
        }
    }

    fun setSeen(email: EmailSummary, seen: Boolean) = updateKeyword(email, "\$seen", seen)

    fun toggleFlag(email: EmailSummary) = updateKeyword(email, "\$flagged", !email.isFlagged)

    private fun updateKeyword(email: EmailSummary, keyword: String, value: Boolean) {
        val patched = email.copy(keywords = if (value) email.keywords + keyword else email.keywords - keyword)
        replaceLocally(patched)
        viewModelScope.launch {
            runCatching { client.setKeyword(email.id, keyword, value) }
                .onSuccess { if (keyword == "\$seen") refreshMailboxCounts() }
                .onFailure { e -> replaceLocally(email); _state.update { it.copy(error = e.message) } }
        }
    }

    /** Moves to Trash, or destroys for good when it already is in Trash. */
    fun delete(email: EmailSummary) {
        val trash = _state.value.byRole("trash")
        removeLocally(email.id)
        viewModelScope.launch {
            runCatching {
                if (trash == null || trash.id in email.mailboxIds) client.destroy(email.id)
                else client.move(email.id, email.mailboxIds, trash.id)
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
            refreshMailboxCounts()
        }
    }

    fun archive(email: EmailSummary) {
        val archive = _state.value.byRole("archive") ?: return
        removeLocally(email.id)
        viewModelScope.launch {
            runCatching { client.move(email.id, email.mailboxIds, archive.id) }
                .onFailure { e -> _state.update { it.copy(error = e.message) } }
            refreshMailboxCounts()
        }
    }

    suspend fun send(mail: OutgoingEmail): Result<Unit> {
        val s = _state.value
        val drafts = s.byRole("drafts") ?: return Result.failure(IllegalStateException("No Drafts mailbox"))
        val sent = s.byRole("sent") ?: return Result.failure(IllegalStateException("No Sent mailbox"))
        return runCatching { client.send(mail, drafts.id, sent.id) }.onSuccess { refreshMailboxCounts() }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun downloadUrl(attachment: io.github.mauricekleindienst.bulwark.data.jmap.Attachment) = client.downloadUrl(attachment)

    val authorization: String get() = client.authorization

    private fun refreshMailboxCounts() {
        viewModelScope.launch {
            runCatching { client.mailboxes() }.onSuccess { boxes ->
                _state.update { it.copy(mailboxes = sortMailboxes(boxes)) }
            }
        }
    }

    private fun replaceLocally(email: EmailSummary) {
        _state.update { s -> s.copy(emails = s.emails.map { if (it.id == email.id) email else it }) }
        _detail.update { d -> d.email?.let { if (it.summary.id == email.id) d.copy(email = it.copy(summary = email)) else d } ?: d }
    }

    private fun removeLocally(id: String) {
        _state.update { s -> s.copy(emails = s.emails.filterNot { it.id == id }, total = s.total?.minus(1)) }
    }

    companion object {
        fun sortMailboxes(boxes: List<Mailbox>): List<Mailbox> = boxes.sortedWith(
            compareBy<Mailbox> { b -> ROLE_ORDER.indexOf(b.role).let { if (it < 0) ROLE_ORDER.size else it } }
                .thenBy { it.sortOrder }
                .thenBy { it.name.lowercase() },
        )
    }
}
