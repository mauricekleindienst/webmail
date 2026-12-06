package io.github.mauricekleindienst.bulwark.data.jmap

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class JmapClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: JmapClient

    private fun sessionJson() = """
        {"username":"ada@example.com",
         "apiUrl":"${server.url("/jmap/")}",
         "downloadUrl":"/jmap/download/{accountId}/{blobId}/{name}?accept={type}",
         "uploadUrl":"/jmap/upload/{accountId}/",
         "eventSourceUrl":"/jmap/eventsource/",
         "primaryAccounts":{"urn:ietf:params:jmap:mail":"acc1","urn:ietf:params:jmap:submission":"acc1"},
         "accounts":{"acc1":{}},"capabilities":{}}
    """.trimIndent()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = JmapClient(server.url("/").toString(), "ada@example.com", "pässwörd")
    }

    @After
    fun tearDown() = server.shutdown()

    private suspend fun connect() {
        server.enqueue(MockResponse().setBody(sessionJson()))
        client.connect()
        server.takeRequest()
    }

    @Test
    fun `session discovery follows same-host redirect and keeps Authorization`() = runTest {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/jmap/session"))
        server.enqueue(MockResponse().setBody(sessionJson()))

        val session = client.connect()

        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("/.well-known/jmap", first.path)
        assertEquals("/jmap/session", second.path)
        val expected = JmapClient.basicAuth("ada@example.com", "pässwörd")
        assertEquals(expected, first.getHeader("Authorization"))
        assertEquals(expected, second.getHeader("Authorization"))
        assertEquals("acc1", session.mailAccountId)
        assertTrue(session.downloadUrl.startsWith(server.url("/").toString().trimEnd('/') + "/jmap/download/"))
    }

    @Test
    fun `401 is reported as sign-in failure`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        try {
            client.connect(); fail("expected exception")
        } catch (e: JmapException) {
            assertTrue(e.message!!.contains("401"))
        }
    }

    @Test
    fun `emails keeps query order and parses keywords`() = runTest {
        connect()
        server.enqueue(MockResponse().setBody("""
            {"methodResponses":[
              ["Email/query",{"ids":["b","a"],"total":2,"position":0},"q"],
              ["Email/get",{"list":[
                {"id":"a","threadId":"t1","mailboxIds":{"inbox":true},"keywords":{"${'$'}seen":true},
                 "from":[{"name":"Bob","email":"bob@example.com"}],"subject":"Hi","preview":"p","receivedAt":"2026-01-01T10:00:00Z","hasAttachment":false},
                {"id":"b","threadId":"t2","mailboxIds":{"inbox":true},"keywords":{},
                 "from":[{"email":"eve@example.com"}],"subject":"Yo","preview":"q","receivedAt":"2026-01-02T10:00:00Z","hasAttachment":true}
              ]},"g"]
            ],"sessionState":"s"}
        """.trimIndent()))

        val page = client.emails("inbox")

        assertEquals(listOf("b", "a"), page.emails.map { it.id })
        assertEquals(false, page.emails[0].isSeen)
        assertEquals(true, page.emails[1].isSeen)
        assertEquals("eve@example.com", page.emails[0].from.single().display)

        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val query = body["methodCalls"]!!.jsonArray[0].jsonArray
        assertEquals("Email/query", query[0].jsonPrimitive.content)
        assertEquals("inbox", query[1].jsonObject["filter"]!!.jsonObject["inMailbox"]!!.jsonPrimitive.content)
    }

    @Test
    fun `send creates a draft and moves it to Sent on success`() = runTest {
        connect()
        server.enqueue(MockResponse().setBody("""
            {"methodResponses":[
              ["Email/set",{"created":{"draft":{"id":"m1"}}},"0"],
              ["EmailSubmission/set",{"created":{"send":{"id":"s1"}}},"1"],
              ["Email/set",{"updated":{"m1":null}},"1"]
            ]}
        """.trimIndent()))

        client.send(
            OutgoingEmail(
                identity = Identity("id1", "Ada", "ada@example.com"),
                to = listOf(EmailAddress("Bob", "bob@example.com")),
                subject = "Hello",
                body = "Body",
                inReplyTo = listOf("<x@y>"),
            ),
            draftsId = "drafts", sentId = "sent",
        )

        val req = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val using = req["using"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("urn:ietf:params:jmap:submission" in using)
        val calls = req["methodCalls"]!!.jsonArray
        val create = calls[0].jsonArray[1].jsonObject["create"]!!.jsonObject["draft"]!!.jsonObject
        assertTrue(create["mailboxIds"]!!.jsonObject.containsKey("drafts"))
        assertEquals("<x@y>", create["inReplyTo"]!!.jsonArray[0].jsonPrimitive.content)
        val submission = calls[1].jsonArray[1].jsonObject
        assertEquals("#draft", submission["create"]!!.jsonObject["send"]!!.jsonObject["emailId"]!!.jsonPrimitive.content)
        val onSuccess = submission["onSuccessUpdateEmail"]!!.jsonObject["#send"]!!.jsonObject
        assertEquals("true", onSuccess["mailboxIds/sent"]!!.jsonPrimitive.content)
        assertEquals("null", onSuccess["mailboxIds/drafts"].toString())
    }

    @Test
    fun `send surfaces a refused submission`() = runTest {
        connect()
        server.enqueue(MockResponse().setBody("""
            {"methodResponses":[
              ["Email/set",{"created":{"draft":{"id":"m1"}}},"0"],
              ["EmailSubmission/set",{"notCreated":{"send":{"type":"forbiddenFrom","description":"nope"}}},"1"]
            ]}
        """.trimIndent()))
        try {
            client.send(
                OutgoingEmail(Identity("i", "", "a@b.c"), listOf(EmailAddress(null, "x@y.z")), subject = "", body = ""),
                "d", "s",
            )
            fail("expected exception")
        } catch (e: JmapException) {
            assertEquals("forbiddenFrom: nope", e.message)
        }
    }

    @Test
    fun `html page instead of session gives a readable error`() = runTest {
        server.enqueue(MockResponse().setBody("<!DOCTYPE html><html></html>"))
        try {
            client.connect(); fail("expected exception")
        } catch (e: JmapException) {
            assertTrue(e.message!!.startsWith("No JMAP server at"))
        }
    }

    @Test
    fun `method level error throws`() = runTest {
        connect()
        server.enqueue(MockResponse().setBody("""{"methodResponses":[["error",{"type":"accountNotFound"},"0"]]}"""))
        try {
            client.mailboxes(); fail("expected exception")
        } catch (e: JmapException) {
            assertTrue(e.message!!.contains("accountNotFound"))
        }
    }

    @Test
    fun `detail prefers html body and lists attachments`() {
        val obj = Json.parseToJsonElement("""
            {"id":"a","threadId":"t","mailboxIds":{},"keywords":{},"subject":"s","preview":"","receivedAt":"",
             "htmlBody":[{"partId":"2","type":"text/html"}],
             "textBody":[{"partId":"1","type":"text/plain"}],
             "bodyValues":{"1":{"value":"plain"},"2":{"value":"<b>rich</b>"}},
             "attachments":[{"blobId":"B1","name":"a.pdf","type":"application/pdf","size":2048}]}
        """.trimIndent()).jsonObject
        val detail = client.parseDetail(obj)
        assertEquals("<b>rich</b>", detail.htmlBody)
        assertEquals("plain", detail.textBody)
        assertEquals("a.pdf", detail.attachments.single().name)
    }

    @Test
    fun `text only mail has no html body`() {
        val obj = Json.parseToJsonElement("""
            {"id":"a","mailboxIds":{},"keywords":{},
             "htmlBody":[{"partId":"1","type":"text/plain"}],
             "textBody":[{"partId":"1","type":"text/plain"}],
             "bodyValues":{"1":{"value":"plain"}}}
        """.trimIndent()).jsonObject
        assertNull(client.parseDetail(obj).htmlBody)
    }

    @Test
    fun `address list parsing`() {
        val list = JmapClient.parseAddressList("a@b.c, \"Bob B\" <bob@x.y>; ")
        assertEquals(listOf(EmailAddress(null, "a@b.c"), EmailAddress("Bob B", "bob@x.y")), list)
    }

    @Test
    fun `server url normalisation`() {
        assertEquals("https://mail.example.com", JmapClient.normalizeServerUrl(" mail.example.com/ "))
        assertEquals("http://10.0.2.2:8080", JmapClient.normalizeServerUrl("http://10.0.2.2:8080"))
    }
}
