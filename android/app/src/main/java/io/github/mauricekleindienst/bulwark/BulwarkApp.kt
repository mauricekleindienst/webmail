package io.github.mauricekleindienst.bulwark

import android.app.Application
import io.github.mauricekleindienst.bulwark.data.AccountStore
import io.github.mauricekleindienst.bulwark.data.SavedAccount
import io.github.mauricekleindienst.bulwark.data.jmap.JmapClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Holds the signed-in [JmapClient] for the whole process. */
class BulwarkApp : Application() {
    lateinit var accounts: AccountStore
        private set

    private val _client = MutableStateFlow<JmapClient?>(null)
    val client: StateFlow<JmapClient?> = _client.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        accounts = AccountStore(this)
    }

    /** Connects with the given credentials; saves them only once the session loads. */
    suspend fun signIn(account: SavedAccount, remember: Boolean = true): JmapClient {
        val client = JmapClient(account.serverUrl, account.username, account.password)
        client.connect()
        if (remember) accounts.save(account.copy(serverUrl = client.serverUrl))
        _client.value = client
        return client
    }

    fun signOut() {
        accounts.clear()
        _client.value = null
    }
}
