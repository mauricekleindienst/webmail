package io.github.mauricekleindienst.bulwark

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.mauricekleindienst.bulwark.data.jmap.JmapClient
import io.github.mauricekleindienst.bulwark.ui.compose.ComposeDraft
import io.github.mauricekleindienst.bulwark.ui.compose.ComposeScreen
import io.github.mauricekleindienst.bulwark.ui.login.LoginScreen
import io.github.mauricekleindienst.bulwark.ui.mail.EmailDetailScreen
import io.github.mauricekleindienst.bulwark.ui.mail.MailListScreen
import io.github.mauricekleindienst.bulwark.ui.mail.MailViewModel
import io.github.mauricekleindienst.bulwark.ui.theme.BulwarkTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A `mailto:` link the app was opened with, waiting for the composer. */
    private val pendingMailto = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        val app = application as BulwarkApp
        setContent {
            BulwarkTheme {
                Surface(Modifier.fillMaxSize()) { Root(app, pendingMailto) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SENDTO && intent.data?.scheme == "mailto") {
            pendingMailto.value = intent.data.toString()
        }
    }
}

@Composable
private fun Root(app: BulwarkApp, pendingMailto: MutableStateFlow<String?>) {
    val client by app.client.collectAsStateWithLifecycle()
    val saved = remember { app.accounts.load() }
    var restoring by remember { mutableStateOf(saved != null && app.client.value == null) }

    LaunchedEffect(Unit) {
        if (restoring && saved != null) {
            runCatching { app.signIn(saved, remember = false) }
            restoring = false
        }
    }

    val current = client
    when {
        restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        current == null -> LoginScreen(initial = saved) { account ->
            runCatching { app.signIn(account) }.map { }
        }
        else -> MailNavigation(current, app, pendingMailto)
    }
}

@Composable
private fun MailNavigation(client: JmapClient, app: BulwarkApp, pendingMailto: MutableStateFlow<String?>) {
    val vm: MailViewModel = viewModel(key = "mail-${System.identityHashCode(client)}") { MailViewModel(client) }
    val nav = rememberNavController()
    var draft by remember { mutableStateOf(ComposeDraft()) }
    val identities by vm.identities.collectAsStateWithLifecycle()
    val mailto by pendingMailto.collectAsStateWithLifecycle()

    LaunchedEffect(mailto) {
        mailto?.let {
            draft = ComposeDraft.fromMailto(it)
            pendingMailto.value = null
            nav.navigate("compose")
        }
    }

    NavHost(nav, startDestination = "list") {
        composable("list") {
            MailListScreen(
                vm = vm,
                username = client.session?.username.orEmpty(),
                onOpen = { vm.openEmail(it.id); nav.navigate("detail") },
                onCompose = { draft = ComposeDraft(); nav.navigate("compose") },
                onSignOut = { app.signOut() },
            )
        }
        composable("detail") {
            EmailDetailScreen(
                vm = vm,
                onBack = { nav.popBackStack() },
                onReply = { email, mode ->
                    val own = identities.map { it.email }.toSet() + client.session?.username.orEmpty()
                    draft = ComposeDraft.from(email, mode, own)
                    nav.navigate("compose")
                },
            )
        }
        composable("compose") {
            ComposeScreen(vm = vm, draft = draft, onClose = { nav.popBackStack() })
        }
    }
}
