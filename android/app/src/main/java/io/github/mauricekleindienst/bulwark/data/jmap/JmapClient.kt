package io.github.mauricekleindienst.bulwark.data.jmap

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

private const val CORE = "urn:ietf:params:jmap:core"
private const val MAIL = "urn:ietf:params:jmap:mail"
private const val SUBMISSION = "urn:ietf:params:jmap:submission"

private val SUMMARY_PROPERTIES = listOf(
    "id", "threadId", "mailboxIds", "keywords", "from", "subject", "preview", "receivedAt", "hasAttachment",
)
private val DETAIL_PROPERTIES = SUMMARY_PROPERTIES + listOf(
    "to", "cc", "replyTo", "messageId", "references", "htmlBody", "textBody", "attachments", "bodyValues",
)

/**
 * A small JMAP (RFC 8620 / RFC 8621) client for Stalwart, modelled on the web
 * client in lib/jmap/client.ts: Basic auth, session discovery through
 * /.well-known/jmap and send via Email/set + EmailSubmission/set with
 * onSuccessUpdateEmail moving the draft to Sent.
 */
class JmapClient(
    serverUrl: String,
    username: String,
    password: String,
    private val http: OkHttpClient = defaultHttpClient(),
) {
    val serverUrl: String = normalizeServerUrl(serverUrl)
    private val authHeader = basicAuth(username, password)
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    var session: JmapSession? = null
        private set

    private val requireSession: JmapSession
        get() = session ?: throw JmapException("Not connected")

    // ---------------------------------------------------------------- session

    suspend fun connect(): JmapSession = withContext(Dispatchers.IO) {
        val start = "$serverUrl/.well-known/jmap".toHttpUrlOrNull()
            ?: throw JmapException("Invalid server URL")
        val body = fetchFollowingRedirects(start)
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw JmapException("No JMAP server at $serverUrl (the response is not a JMAP session)", it)
        }
        parseSession(obj, start).also { session = it }
    }

    /**
     * Follows redirects by hand so the Authorization header survives a
     * redirect to the canonical session URL on the same host (Stalwart sends
     * /.well-known/jmap to /jmap/session). OkHttp drops it on any host change,
     * which is the right call for a different host, so we only re-add it then.
     */
    private fun fetchFollowingRedirects(start: HttpUrl): String {
        var url = start
        repeat(6) {
            val request = Request.Builder().url(url).get().apply {
                if (url.host == start.host) header("Authorization", authHeader)
            }.build()
            http.newBuilder().followRedirects(false).followSslRedirects(false).build()
                .newCall(request).execute().use { response ->
                    if (response.isRedirect) {
                        val location = response.header("Location")
                            ?: throw JmapException("Redirect without Location")
                        url = url.resolve(location) ?: throw JmapException("Bad redirect: $location")
                        return@repeat
                    }
                    return response.bodyOrThrow()
                }
        }
        throw JmapException("Too many redirects")
    }

    internal fun parseSession(obj: JsonObject, base: HttpUrl): JmapSession {
        val primary = obj["primaryAccounts"]?.jsonObject
            ?: throw JmapException("Session has no primaryAccounts")
        val mailAccount = primary[MAIL]?.jsonPrimitive?.contentOrNull
            ?: throw JmapException("No mail account found in session")
        fun absolute(key: String): String? = obj[key]?.jsonPrimitive?.contentOrNull?.let { raw ->
            // Templates contain {braces}, which HttpUrl refuses: resolve only the prefix.
            if (raw.startsWith("http://") || raw.startsWith("https://")) raw
            else base.resolve("/")!!.toString().trimEnd('/') + "/" + raw.trimStart('/')
        }
        return JmapSession(
            username = obj["username"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            apiUrl = absolute("apiUrl") ?: throw JmapException("Session has no apiUrl"),
            downloadUrl = absolute("downloadUrl") ?: throw JmapException("Session has no downloadUrl"),
            uploadUrl = absolute("uploadUrl").orEmpty(),
            eventSourceUrl = absolute("eventSourceUrl"),
            mailAccountId = mailAccount,
            submissionAccountId = primary[SUBMISSION]?.jsonPrimitive?.contentOrNull,
        )
    }

    // ---------------------------------------------------------------- core

    /** Sends one JMAP request and returns its methodResponses by call id. */
    suspend fun call(
        methodCalls: List<Triple<String, JsonObject, String>>,
        using: List<String> = listOf(CORE, MAIL),
    ): Map<String, Pair<String, JsonObject>> = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            putJsonArray("using") { using.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("methodCalls") {
                methodCalls.forEach { (name, args, id) ->
                    add(buildJsonArray { add(JsonPrimitive(name)); add(args); add(JsonPrimitive(id)) })
                }
            }
        }
        val request = Request.Builder()
            .url(requireSession.apiUrl)
            .header("Authorization", authHeader)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val body = http.newCall(request).execute().use { it.bodyOrThrow() }
        val responses = json.parseToJsonElement(body).jsonObject["methodResponses"]?.jsonArray
            ?: throw JmapException("Response has no methodResponses")
        val result = linkedMapOf<String, Pair<String, JsonObject>>()
        for (entry in responses) {
            val arr = entry.jsonArray
            val name = arr[0].jsonPrimitive.content
            val args = arr[1].jsonObject
            val id = arr[2].jsonPrimitive.content
            if (name == "error") {
                val type = args["type"]?.jsonPrimitive?.contentOrNull ?: "unknown"
                val description = args["description"]?.jsonPrimitive?.contentOrNull
                throw JmapException("JMAP error ($type)${description?.let { ": $it" } ?: ""}")
            }
            result[id] = name to args
        }
        result
    }

    private suspend fun single(name: String, args: JsonObject, using: List<String> = listOf(CORE, MAIL)): JsonObject =
        call(listOf(Triple(name, args, "0")), using)["0"]?.second
            ?: throw JmapException("No response to $name")

    // ---------------------------------------------------------------- mail

    suspend fun mailboxes(): List<Mailbox> {
        val res = single("Mailbox/get", buildJsonObject {
            put("accountId", requireSession.mailAccountId)
            put("ids", JsonNull)
            putJsonArray("properties") {
                listOf("id", "name", "role", "parentId", "sortOrder", "totalEmails", "unreadEmails")
                    .forEach { add(JsonPrimitive(it)) }
            }
        })
        return res.list("list").map { parseMailbox(it.jsonObject) }
    }

    suspend fun emails(mailboxId: String?, position: Int = 0, limit: Int = 50, search: String? = null): EmailPage {
        val accountId = requireSession.mailAccountId
        val responses = call(listOf(
            Triple("Email/query", buildJsonObject {
                put("accountId", accountId)
                putJsonObject("filter") {
                    if (mailboxId != null) put("inMailbox", mailboxId)
                    if (!search.isNullOrBlank()) put("text", search)
                }
                putJsonArray("sort") {
                    add(buildJsonObject { put("property", "receivedAt"); put("isAscending", false) })
                }
                put("position", position)
                put("limit", limit)
                put("calculateTotal", true)
            }, "q"),
            Triple("Email/get", buildJsonObject {
                put("accountId", accountId)
                putJsonObject("#ids") {
                    put("resultOf", "q")
                    put("name", "Email/query")
                    put("path", "/ids")
                }
                putJsonArray("properties") { SUMMARY_PROPERTIES.forEach { add(JsonPrimitive(it)) } }
            }, "g"),
        ))
        val query = responses["q"]?.second ?: throw JmapException("No Email/query response")
        val order = query.list("ids").map { it.jsonPrimitive.content }
        val byId = responses["g"]?.second?.list("list").orEmpty()
            .map { parseSummary(it.jsonObject) }.associateBy { it.id }
        return EmailPage(
            emails = order.mapNotNull { byId[it] },
            total = query["total"]?.jsonPrimitive?.intOrNull,
            position = query["position"]?.jsonPrimitive?.intOrNull ?: position,
        )
    }

    suspend fun email(id: String): EmailDetail {
        val res = single("Email/get", buildJsonObject {
            put("accountId", requireSession.mailAccountId)
            putJsonArray("ids") { add(JsonPrimitive(id)) }
            putJsonArray("properties") { DETAIL_PROPERTIES.forEach { add(JsonPrimitive(it)) } }
            put("fetchHTMLBodyValues", true)
            put("fetchTextBodyValues", true)
            put("maxBodyValueBytes", 2_000_000)
        })
        val obj = res.list("list").firstOrNull()?.jsonObject ?: throw JmapException("Email not found")
        return parseDetail(obj)
    }

    suspend fun setKeyword(emailId: String, keyword: String, value: Boolean) =
        updateEmail(emailId, buildJsonObject { put("keywords/$keyword", if (value) JsonPrimitive(true) else JsonNull) })

    suspend fun move(emailId: String, fromMailboxIds: Set<String>, toMailboxId: String) =
        updateEmail(emailId, buildJsonObject {
            fromMailboxIds.filter { it != toMailboxId }.forEach { put("mailboxIds/$it", JsonNull) }
            put("mailboxIds/$toMailboxId", true)
        })

    suspend fun destroy(emailId: String) {
        val res = single("Email/set", buildJsonObject {
            put("accountId", requireSession.mailAccountId)
            putJsonArray("destroy") { add(JsonPrimitive(emailId)) }
        })
        res["notDestroyed"]?.jsonObject?.get(emailId)?.let { throw JmapException(setErrorMessage(it)) }
    }

    private suspend fun updateEmail(emailId: String, patch: JsonObject) {
        val res = single("Email/set", buildJsonObject {
            put("accountId", requireSession.mailAccountId)
            putJsonObject("update") { put(emailId, patch) }
        })
        res["notUpdated"]?.jsonObject?.get(emailId)?.let { throw JmapException(setErrorMessage(it)) }
    }

    suspend fun identities(): List<Identity> {
        val session = requireSession
        val res = single("Identity/get", buildJsonObject {
            put("accountId", session.submissionAccountId ?: session.mailAccountId)
            put("ids", JsonNull)
        }, listOf(CORE, MAIL, SUBMISSION))
        return res.list("list").map {
            val o = it.jsonObject
            Identity(o.str("id")!!, o.str("name").orEmpty(), o.str("email").orEmpty())
        }
    }

    /**
     * Creates the message in Drafts and submits it; on success the server
     * moves it to Sent and clears `$draft` in the same request.
     */
    suspend fun send(mail: OutgoingEmail, draftsId: String, sentId: String) {
        val session = requireSession
        val responses = call(listOf(
            Triple("Email/set", buildJsonObject {
                put("accountId", session.mailAccountId)
                putJsonObject("create") {
                    putJsonObject("draft") {
                        putJsonObject("mailboxIds") { put(draftsId, true) }
                        putJsonObject("keywords") { put("\$draft", true); put("\$seen", true) }
                        put("from", addresses(listOf(EmailAddress(mail.identity.name, mail.identity.email))))
                        put("to", addresses(mail.to))
                        if (mail.cc.isNotEmpty()) put("cc", addresses(mail.cc))
                        if (mail.bcc.isNotEmpty()) put("bcc", addresses(mail.bcc))
                        put("subject", mail.subject)
                        if (mail.inReplyTo.isNotEmpty()) put("inReplyTo", strings(mail.inReplyTo))
                        if (mail.references.isNotEmpty()) put("references", strings(mail.references))
                        putJsonObject("bodyValues") { putJsonObject("body") { put("value", mail.body) } }
                        putJsonArray("textBody") {
                            add(buildJsonObject { put("partId", "body"); put("type", "text/plain") })
                        }
                    }
                }
            }, "0"),
            Triple("EmailSubmission/set", buildJsonObject {
                put("accountId", session.submissionAccountId ?: session.mailAccountId)
                putJsonObject("create") {
                    putJsonObject("send") {
                        put("emailId", "#draft")
                        put("identityId", mail.identity.id)
                    }
                }
                putJsonObject("onSuccessUpdateEmail") {
                    putJsonObject("#send") {
                        put("mailboxIds/$draftsId", JsonNull)
                        put("mailboxIds/$sentId", true)
                        put("keywords/\$draft", JsonNull)
                    }
                }
            }, "1"),
        ), listOf(CORE, MAIL, SUBMISSION))

        responses["0"]?.second?.get("notCreated")?.jsonObject?.get("draft")?.let {
            throw JmapException(setErrorMessage(it))
        }
        responses["1"]?.second?.get("notCreated")?.jsonObject?.get("send")?.let {
            throw JmapException(setErrorMessage(it))
        }
    }

    /** The download URL of a blob, from the session's URL template (RFC 8620 §6.2). */
    fun downloadUrl(attachment: Attachment): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return requireSession.downloadUrl
            .replace("{accountId}", enc(requireSession.mailAccountId))
            .replace("{blobId}", enc(attachment.blobId))
            .replace("{type}", enc(attachment.type))
            .replace("{name}", enc(attachment.name ?: "attachment"))
    }

    val authorization: String get() = authHeader

    // ---------------------------------------------------------------- parsing

    private fun parseMailbox(o: JsonObject) = Mailbox(
        id = o.str("id")!!,
        name = o.str("name").orEmpty(),
        role = o.str("role"),
        parentId = o.str("parentId"),
        sortOrder = o["sortOrder"]?.jsonPrimitive?.intOrNull ?: 0,
        totalEmails = o["totalEmails"]?.jsonPrimitive?.intOrNull ?: 0,
        unreadEmails = o["unreadEmails"]?.jsonPrimitive?.intOrNull ?: 0,
    )

    internal fun parseSummary(o: JsonObject) = EmailSummary(
        id = o.str("id")!!,
        threadId = o.str("threadId").orEmpty(),
        mailboxIds = o.trueKeys("mailboxIds"),
        keywords = o.trueKeys("keywords"),
        from = parseAddresses(o["from"]),
        subject = o.str("subject").orEmpty(),
        preview = o.str("preview").orEmpty(),
        receivedAt = o.str("receivedAt").orEmpty(),
        hasAttachment = o["hasAttachment"]?.jsonPrimitive?.booleanOrNull ?: false,
    )

    internal fun parseDetail(o: JsonObject): EmailDetail {
        val values = o["bodyValues"] as? JsonObject
        fun bodyOf(key: String): String? {
            val parts = (o[key] as? JsonArray).orEmpty()
            if (parts.isEmpty()) return null
            return parts.mapNotNull { part ->
                val partId = part.jsonObject.str("partId") ?: return@mapNotNull null
                values?.get(partId)?.jsonObject?.str("value")
            }.joinToString("\n").ifEmpty { null }
        }
        val htmlParts = (o["htmlBody"] as? JsonArray).orEmpty()
        val isHtml = htmlParts.any { it.jsonObject.str("type") == "text/html" }
        return EmailDetail(
            summary = parseSummary(o),
            to = parseAddresses(o["to"]),
            cc = parseAddresses(o["cc"]),
            replyTo = parseAddresses(o["replyTo"]),
            messageId = (o["messageId"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content },
            references = (o["references"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content },
            htmlBody = if (isHtml) bodyOf("htmlBody") else null,
            textBody = bodyOf("textBody"),
            attachments = (o["attachments"] as? JsonArray).orEmpty().mapNotNull { el ->
                val a = el.jsonObject
                Attachment(
                    blobId = a.str("blobId") ?: return@mapNotNull null,
                    name = a.str("name"),
                    type = a.str("type") ?: "application/octet-stream",
                    size = a["size"]?.jsonPrimitive?.longOrNull ?: 0,
                )
            },
        )
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

        /** RFC 7617 Basic credentials, UTF-8 encoded (what Stalwart decodes). */
        fun basicAuth(username: String, password: String): String =
            "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

        /** `mail.example.com` → `https://mail.example.com`, without a trailing slash. */
        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
        }

        fun parseAddresses(el: JsonElement?): List<EmailAddress> = (el as? JsonArray).orEmpty().mapNotNull {
            val o = it as? JsonObject ?: return@mapNotNull null
            EmailAddress(o.str("name"), o.str("email") ?: return@mapNotNull null)
        }

        /** Parses `a@b.c, Name <d@e.f>` as typed into the composer. */
        fun parseAddressList(input: String): List<EmailAddress> =
            input.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.map { token ->
                val match = Regex("^(.*)<([^>]+)>$").find(token)
                if (match != null) {
                    EmailAddress(match.groupValues[1].trim().trim('"').ifEmpty { null }, match.groupValues[2].trim())
                } else {
                    EmailAddress(null, token)
                }
            }
    }
}

private fun Response.bodyOrThrow(): String {
    val text = body?.string().orEmpty()
    if (code == 401) throw JmapException("Anmeldung fehlgeschlagen (401)")
    if (!isSuccessful) throw JmapException("HTTP $code: ${text.take(200)}")
    return text
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.list(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
private fun JsonObject.trueKeys(key: String): Set<String> =
    (this[key] as? JsonObject)?.filterValues { (it as? JsonPrimitive)?.booleanOrNull == true }?.keys.orEmpty()

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())

private fun addresses(list: List<EmailAddress>) = buildJsonArray {
    list.forEach { a -> add(buildJsonObject { a.name?.let { put("name", it) }; put("email", a.email) }) }
}

private fun strings(list: List<String>) = buildJsonArray { list.forEach { add(JsonPrimitive(it)) } }

private fun setErrorMessage(el: JsonElement): String {
    val o = el.jsonObject
    val type = o.str("type") ?: "error"
    return o.str("description")?.let { "$type: $it" } ?: type
}
