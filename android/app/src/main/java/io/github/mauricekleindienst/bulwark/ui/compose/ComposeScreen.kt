package io.github.mauricekleindienst.bulwark.ui.compose

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mauricekleindienst.bulwark.R
import io.github.mauricekleindienst.bulwark.data.jmap.JmapClient
import io.github.mauricekleindienst.bulwark.data.jmap.OutgoingEmail
import io.github.mauricekleindienst.bulwark.ui.mail.MailViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposeScreen(vm: MailViewModel, draft: ComposeDraft, onClose: () -> Unit) {
    val identities by vm.identities.collectAsStateWithLifecycle()
    var identityId by rememberSaveable { mutableStateOf<String?>(null) }
    val identity = identities.firstOrNull { it.id == identityId } ?: identities.firstOrNull()

    var to by rememberSaveable { mutableStateOf(draft.to) }
    var cc by rememberSaveable { mutableStateOf(draft.cc) }
    var bcc by rememberSaveable { mutableStateOf("") }
    var showCc by rememberSaveable { mutableStateOf(draft.cc.isNotEmpty()) }
    var subject by rememberSaveable { mutableStateOf(draft.subject) }
    var body by rememberSaveable { mutableStateOf(draft.body) }
    var sending by remember { mutableStateOf(false) }
    var identityMenu by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val noRecipient = stringResource(R.string.no_recipient)
    val sentMessage = stringResource(R.string.sent)

    fun send() {
        val recipients = JmapClient.parseAddressList(to)
        if (recipients.isEmpty()) {
            Toast.makeText(context, noRecipient, Toast.LENGTH_SHORT).show(); return
        }
        val from = identity ?: return
        sending = true
        scope.launch {
            vm.send(
                OutgoingEmail(
                    identity = from,
                    to = recipients,
                    cc = JmapClient.parseAddressList(cc),
                    bcc = JmapClient.parseAddressList(bcc),
                    subject = subject,
                    body = body,
                    inReplyTo = draft.inReplyTo,
                    references = draft.references,
                ),
            ).onSuccess {
                Toast.makeText(context, sentMessage, Toast.LENGTH_SHORT).show()
                onClose()
            }.onFailure {
                Toast.makeText(context, it.message ?: "Error", Toast.LENGTH_LONG).show()
            }
            sending = false
        }
    }

    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        disabledContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.compose)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.back)) } },
                actions = {
                    if (sending) {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { send() }, enabled = identity != null) {
                            Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())) {
            ExposedDropdownMenuBox(expanded = identityMenu, onExpandedChange = { identityMenu = it }) {
                TextField(
                    value = identity?.let { if (it.name.isBlank()) it.email else "${it.name} <${it.email}>" }.orEmpty(),
                    onValueChange = {}, readOnly = true,
                    label = { Text(stringResource(R.string.from)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = identityMenu) },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = identityMenu, onDismissRequest = { identityMenu = false }) {
                    identities.forEach { id ->
                        DropdownMenuItem(
                            text = { Text(if (id.name.isBlank()) id.email else "${id.name} <${id.email}>") },
                            onClick = { identityId = id.id; identityMenu = false },
                        )
                    }
                }
            }
            HorizontalDivider()
            TextField(
                value = to, onValueChange = { to = it },
                label = { Text(stringResource(R.string.to)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                trailingIcon = {
                    IconButton(onClick = { showCc = !showCc }) {
                        Icon(if (showCc) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, "${stringResource(R.string.cc)}/${stringResource(R.string.bcc)}")
                    }
                },
                colors = fieldColors, modifier = Modifier.fillMaxWidth(),
            )
            if (showCc) {
                HorizontalDivider()
                TextField(cc, { cc = it }, label = { Text(stringResource(R.string.cc)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = fieldColors, modifier = Modifier.fillMaxWidth())
                HorizontalDivider()
                TextField(bcc, { bcc = it }, label = { Text(stringResource(R.string.bcc)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = fieldColors, modifier = Modifier.fillMaxWidth())
            }
            HorizontalDivider()
            TextField(subject, { subject = it }, label = { Text(stringResource(R.string.subject)) },
                singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
            HorizontalDivider()
            TextField(
                body, { body = it },
                placeholder = { Text(stringResource(R.string.body)) },
                textStyle = MaterialTheme.typography.bodyLarge,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp),
            )
        }
    }
}
