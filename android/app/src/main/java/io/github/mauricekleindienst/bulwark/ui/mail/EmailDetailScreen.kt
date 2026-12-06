package io.github.mauricekleindienst.bulwark.ui.mail

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.ReplyAll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Attachment
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mauricekleindienst.bulwark.R
import io.github.mauricekleindienst.bulwark.data.jmap.Attachment
import io.github.mauricekleindienst.bulwark.data.jmap.EmailAddress
import io.github.mauricekleindienst.bulwark.data.jmap.EmailDetail
import io.github.mauricekleindienst.bulwark.ui.humanSize
import io.github.mauricekleindienst.bulwark.ui.longDate
import java.io.ByteArrayInputStream

enum class ReplyMode { REPLY, REPLY_ALL, FORWARD }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmailDetailScreen(
    vm: MailViewModel,
    onBack: () -> Unit,
    onReply: (EmailDetail, ReplyMode) -> Unit,
) {
    val detail by vm.detail.collectAsStateWithLifecycle()
    val mailState by vm.state.collectAsStateWithLifecycle()
    val email = detail.email

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    if (email != null) {
                        val s = email.summary
                        if (mailState.byRole("archive") != null && mailState.byRole("archive")!!.id !in s.mailboxIds) {
                            IconButton(onClick = { vm.archive(s); onBack() }) {
                                Icon(Icons.Outlined.Archive, stringResource(R.string.archive))
                            }
                        }
                        IconButton(onClick = { vm.delete(s); onBack() }) {
                            Icon(Icons.Outlined.Delete, stringResource(R.string.delete))
                        }
                        IconButton(onClick = { vm.setSeen(s, false); onBack() }) {
                            Icon(Icons.Outlined.MarkEmailUnread, stringResource(R.string.mark_unread))
                        }
                        IconButton(onClick = { vm.toggleFlag(s) }) {
                            if (s.isFlagged) Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.tertiary)
                            else Icon(Icons.Filled.StarBorder, stringResource(R.string.star))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (email != null) {
                BottomAppBar {
                    TextButton(onClick = { onReply(email, ReplyMode.REPLY) }, Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.Reply, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.reply))
                    }
                    TextButton(onClick = { onReply(email, ReplyMode.REPLY_ALL) }, Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.ReplyAll, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.reply_all))
                    }
                    TextButton(onClick = { onReply(email, ReplyMode.FORWARD) }, Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.Forward, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.forward))
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                detail.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                detail.error != null -> Text(detail.error!!, Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.error)
                email != null -> EmailBody(email, vm)
            }
        }
    }
}

@Composable
private fun EmailBody(email: EmailDetail, vm: MailViewModel) {
    val context = LocalContext.current
    var allowRemote by rememberSaveable(email.summary.id) { mutableStateOf(false) }
    val html = email.htmlBody
    Column(Modifier.fillMaxSize().let { if (html == null) it.verticalScroll(rememberScrollState()) else it }) {
        Column(Modifier.padding(16.dp)) {
            Text(
                email.summary.subject.ifBlank { stringResource(R.string.no_subject) },
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(12.dp))
            Text(email.summary.from.joinToString { it.formatted }, style = MaterialTheme.typography.titleSmall)
            AddressLine(stringResource(R.string.to), email.to)
            AddressLine(stringResource(R.string.cc), email.cc)
            Text(longDate(email.summary.receivedAt), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (email.attachments.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                email.attachments.forEach { a ->
                    AssistChip(
                        onClick = { download(context, vm.downloadUrl(a), vm.authorization, a) },
                        label = { Text("${a.name ?: "attachment"} · ${humanSize(a.size)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Outlined.Attachment, null, Modifier.size(18.dp)) },
                    )
                }
            }
        }
        HorizontalDivider()
        if (html != null) {
            if (!allowRemote && REMOTE_REF.containsMatchIn(html)) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.remote_images_blocked), style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f))
                        Button(onClick = { allowRemote = true }) { Text(stringResource(R.string.load_remote_images)) }
                    }
                }
            }
            HtmlView(html, allowRemote, Modifier.fillMaxSize())
        } else {
            SelectionContainer {
                Text(email.textBody.orEmpty(), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun AddressLine(label: String, list: List<EmailAddress>) {
    if (list.isEmpty()) return
    Text(
        "$label: ${list.joinToString { it.display }}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

private val REMOTE_REF = Regex("""(src|background)\s*=\s*["']?https?://|url\(\s*["']?https?://""", RegexOption.IGNORE_CASE)

/**
 * Renders mail HTML with JavaScript off. Remote loads (tracking pixels,
 * images) are answered with an empty response until the user allows them,
 * the same default as the web client. Links open in the browser.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlView(html: String, allowRemote: Boolean, modifier: Modifier) {
    val wrapped = """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="script-src 'none'; object-src 'none'">
        <style>body{margin:12px;font-family:sans-serif;word-wrap:break-word;overflow-wrap:anywhere}
        img{max-width:100%;height:auto}table{max-width:100%}</style></head><body>$html</body></html>
    """.trimIndent()
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
            }
        },
        update = { web ->
            web.settings.blockNetworkLoads = !allowRemote
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    runCatching {
                        view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, request.url))
                    }
                    return true
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val scheme = request.url.scheme
                    if (!allowRemote && (scheme == "http" || scheme == "https")) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return null
                }
            }
            val key = wrapped.hashCode() * 31 + allowRemote.hashCode()
            if (web.tag != key) {
                web.tag = key
                web.loadDataWithBaseURL("about:blank", wrapped, "text/html", "utf-8", null)
            }
        },
    )
}

private fun download(context: Context, url: String, authorization: String, attachment: Attachment) {
    val name = (attachment.name ?: "attachment").replace(Regex("""[\\/:*?"<>|]"""), "_")
    val request = DownloadManager.Request(Uri.parse(url))
        .addRequestHeader("Authorization", authorization)
        .setTitle(name)
        .setMimeType(attachment.type)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
    context.getSystemService(DownloadManager::class.java).enqueue(request)
    Toast.makeText(context, R.string.download_started, Toast.LENGTH_SHORT).show()
}
