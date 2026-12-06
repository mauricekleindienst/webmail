package io.github.mauricekleindienst.bulwark.ui.mail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Attachment
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mauricekleindienst.bulwark.R
import io.github.mauricekleindienst.bulwark.data.jmap.EmailSummary
import io.github.mauricekleindienst.bulwark.data.jmap.Mailbox
import io.github.mauricekleindienst.bulwark.ui.shortDate
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailListScreen(
    vm: MailViewModel,
    username: String,
    onOpen: (EmailSummary) -> Unit,
    onCompose: () -> Unit,
    onSignOut: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); vm.clearError() }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    username, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 20.dp),
                )
                HorizontalDivider()
                LazyColumn(Modifier.weight(1f)) {
                    items(state.mailboxes, key = { it.id }) { box ->
                        NavigationDrawerItem(
                            icon = { Icon(iconFor(box), null) },
                            label = { Text(box.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            badge = { if (box.unreadEmails > 0) Text(box.unreadEmails.toString()) },
                            selected = box.id == state.selectedMailboxId && state.search.isBlank(),
                            onClick = {
                                searching = false; query = ""
                                vm.selectMailbox(box.id)
                                scope.launch { drawer.close() }
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp),
                        )
                    }
                }
                HorizontalDivider()
                NavigationDrawerItem(
                    icon = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
                    label = { Text(stringResource(R.string.sign_out)) },
                    selected = false,
                    onClick = onSignOut,
                    modifier = Modifier.padding(12.dp),
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Filled.Menu, stringResource(R.string.mailboxes))
                        }
                    },
                    title = {
                        if (searching) {
                            TextField(
                                value = query, onValueChange = { query = it },
                                placeholder = { Text(stringResource(R.string.search)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { vm.search(query) }),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(state.selectedMailbox?.name ?: stringResource(R.string.app_name))
                        }
                    },
                    actions = {
                        if (searching) {
                            IconButton(onClick = {
                                searching = false; query = ""
                                if (state.search.isNotBlank()) vm.search("")
                            }) { Icon(Icons.Filled.Close, null) }
                        } else {
                            IconButton(onClick = { searching = true }) {
                                Icon(Icons.Filled.Search, stringResource(R.string.search))
                            }
                        }
                    },
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = onCompose,
                    icon = { Icon(Icons.Filled.Edit, null) },
                    text = { Text(stringResource(R.string.compose)) },
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            PullToRefreshBox(
                isRefreshing = state.loading && state.emails.isNotEmpty(),
                onRefresh = { vm.refreshAll() },
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                if (state.loading && state.emails.isEmpty()) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                EmailList(state, vm, onOpen)
            }
        }
    }
}

@Composable
private fun EmailList(state: MailState, vm: MailViewModel, onOpen: (EmailSummary) -> Unit) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 10
        }
    }
    LaunchedEffect(nearEnd, state.emails.size) { if (nearEnd && state.emails.isNotEmpty()) vm.loadMore() }

    if (!state.loading && state.emails.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.empty_mailbox), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        items(state.emails, key = { it.id }) { email ->
            EmailRow(email, onClick = { onOpen(email) }, onStar = { vm.toggleFlag(email) })
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (state.loadingMore) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        }
    }
}

@Composable
private fun EmailRow(email: EmailSummary, onClick: () -> Unit, onStar: () -> Unit) {
    val unread = !email.isSeen
    val weight = if (unread) FontWeight.Bold else FontWeight.Normal
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).let {
            if (unread) it.background(MaterialTheme.colorScheme.primary, CircleShape) else it
        })
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    email.from.firstOrNull()?.display ?: "—",
                    fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (email.hasAttachment) {
                    Icon(Icons.Outlined.Attachment, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    shortDate(email.receivedAt),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                email.subject.ifBlank { stringResource(R.string.no_subject) },
                fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                email.preview, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onStar) {
            if (email.isFlagged) Icon(Icons.Filled.Star, stringResource(R.string.star), tint = MaterialTheme.colorScheme.tertiary)
            else Icon(Icons.Filled.StarBorder, stringResource(R.string.star), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

private fun iconFor(box: Mailbox): ImageVector = when (box.role) {
    "inbox" -> Icons.Outlined.Inbox
    "drafts" -> Icons.Outlined.Drafts
    "sent" -> Icons.AutoMirrored.Outlined.Send
    "archive" -> Icons.Outlined.Archive
    "junk" -> Icons.Outlined.Report
    "trash" -> Icons.Outlined.Delete
    else -> Icons.Outlined.Folder
}
