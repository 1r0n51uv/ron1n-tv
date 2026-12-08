package it.ron1n.tv.core.nuvio

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceRegistrationTest {
    private val fake = FakeNuvio()
    private var elapsed = 0L
    private val now = 10_000_000L

    @After
    fun tearDown() = fake.close()

    private fun session(expiresAtMs: Long = now + 3_600_000L) =
        NuvioSession(accessToken = "at-0", refreshToken = "rt-0", expiresAtMs = expiresAtMs, userId = "user-1")

    private fun setup(session: NuvioSession? = session()): Pair<NuvioAccount, DeviceRegistration> {
        val client = fake.client()
        val account = NuvioAccount(client, InMemorySessionStore(session), nowMs = { now })
        val registration = DeviceRegistration(
            account = account,
            client = client,
            installationId = { "nuvio-tv-installation" },
            clientVersion = "0.1.0",
            metadata = { DeviceClientMetadata("Salotto", "Android TV 11") },
            elapsedMs = { elapsed },
        )
        return account to registration
    }

    @Test
    fun `registra la TV col token e i dati di Nuvio TV`() = runTest {
        fake.on(NuvioClient.REGISTER_DEVICE, body = "null")
        val (_, registration) = setup()

        assertTrue(registration.registerIfSignedIn(force = true))

        val request = fake.requestsTo(NuvioClient.REGISTER_DEVICE).single()
        assertEquals("Bearer at-0", request.getHeader("Authorization"))
        assertEquals(ANON_KEY, request.getHeader("apikey"))
        val body = request.jsonBody()
        assertEquals("nuvio-tv-installation", body["p_installation_id"]!!.jsonPrimitive.content)
        assertEquals("Nuvio TV", body["p_client_name"]!!.jsonPrimitive.content)
        assertEquals("0.1.0", body["p_client_version"]!!.jsonPrimitive.content)
        assertEquals("Android TV 11", body["p_platform"]!!.jsonPrimitive.content)
        assertEquals("Salotto", body["p_device_name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `al massimo una volta ogni 15 minuti, salvo forzatura`() = runTest {
        repeat(3) { fake.on(NuvioClient.REGISTER_DEVICE, body = "null") }
        val (_, registration) = setup()

        assertTrue(registration.registerIfSignedIn())
        elapsed += 14 * 60 * 1000L
        assertTrue(registration.registerIfSignedIn())
        assertEquals(1, fake.requestsTo(NuvioClient.REGISTER_DEVICE).size)

        assertTrue(registration.registerIfSignedIn(force = true))
        assertEquals(2, fake.requestsTo(NuvioClient.REGISTER_DEVICE).size)

        elapsed += 15 * 60 * 1000L
        assertTrue(registration.registerIfSignedIn())
        assertEquals(3, fake.requestsTo(NuvioClient.REGISTER_DEVICE).size)
    }

    @Test
    fun `senza account non registra`() = runTest {
        val (_, registration) = setup(session = null)

        assertFalse(registration.registerIfSignedIn(force = true))
        assertTrue(fake.requests.isEmpty())
    }

    @Test
    fun `token scaduto per il server, rinnova e riprova`() = runTest {
        fake.on(NuvioClient.REGISTER_DEVICE, code = 401, body = """{"code":"PGRST301","message":"JWT expired"}""")
        fake.on(NuvioClient.REFRESH, body = TOKENS_JSON)
        fake.on(NuvioClient.REGISTER_DEVICE, body = "null")
        val (account, registration) = setup()

        assertTrue(registration.registerIfSignedIn(force = true))

        val calls = fake.requestsTo(NuvioClient.REGISTER_DEVICE)
        assertEquals(listOf("Bearer at-0", "Bearer at-1"), calls.map { it.getHeader("Authorization") })
        assertEquals("rt-0", fake.requestsTo(NuvioClient.REFRESH).single().jsonBody()["refresh_token"]!!.jsonPrimitive.content)
        assertEquals("at-1", account.session.value!!.accessToken)
    }

    @Test
    fun `token scaduto in locale si rinnova prima della chiamata`() = runTest {
        fake.on(NuvioClient.REFRESH, body = TOKENS_JSON)
        fake.on(NuvioClient.REGISTER_DEVICE, body = "null")
        val (_, registration) = setup(session(expiresAtMs = now - 1))

        assertTrue(registration.registerIfSignedIn(force = true))

        assertEquals("Bearer at-1", fake.requestsTo(NuvioClient.REGISTER_DEVICE).single().getHeader("Authorization"))
    }

    @Test
    fun `refresh rifiutato chiude la sessione`() = runTest {
        fake.on(NuvioClient.REFRESH, code = 400, body = """{"error":"invalid_grant"}""")
        val (account, registration) = setup(session(expiresAtMs = now - 1))

        assertFalse(registration.registerIfSignedIn(force = true))
        assertNull(account.session.value)
    }

    @Test
    fun `nome del dispositivo`() {
        assertEquals("Living Room TV", selectDeviceName(" Living Room TV ", "Xiaomi", "F Pro", "Android TV"))
        assertEquals("Xiaomi F Pro", selectDeviceName(null, "Xiaomi", "F Pro", "Android TV"))
        assertEquals("AFTBR92", formatDeviceName("", "AFTBR92", "Android TV"))
        assertEquals("Amazon AFT", formatDeviceName("Amazon", "Amazon AFT", "Android TV"))
        assertEquals("Android TV", formatDeviceName("Amazon", " ", "Android TV"))
        assertEquals("Android TV 11", deviceClientMetadata(null, "Amazon", "AFTBR92", "11", 30).platform)
        assertEquals("Android TV 30", deviceClientMetadata(null, "Amazon", "AFTBR92", " ", 30).platform)
    }

    @Test
    fun `id di installazione`() {
        val id = generateInstallationId()
        assertTrue(id.startsWith("nuvio-tv-"))
        assertTrue(isValidInstallationId(id))
        assertFalse(isValidInstallationId("corto"))
    }

    @Test
    fun `la sessione non stampa i token`() {
        assertFalse(session().toString().contains("at-0"))
    }
}

class AccountAddonsTest {
    private val fake = FakeNuvio()

    @After
    fun tearDown() = fake.close()

    @Test
    fun `addon dell'account in ordine, per il proprietario dei dati`() = kotlinx.coroutines.test.runTest {
        fake.on(NuvioClient.SYNC_OWNER, body = "\"owner-1\"")
        val client = fake.client()
        assertEquals("owner-1", client.syncOwner("at"))

        val path = NuvioClient.ADDONS + "?select=url,name,enabled,sort_order&user_id=eq.owner-1&profile_id=eq.1&order=sort_order.asc"
        fake.on(path, body = """[{"url":"b","sort_order":2},{"url":"a","sort_order":1,"enabled":false}]""")
        val addons = client.accountAddons("at", "owner-1")

        assertEquals(listOf("a", "b"), addons.map { it.url })
        assertEquals(false, addons[0].enabled)
        val request = fake.requestsTo(path).single()
        assertEquals("GET", request.method)
        assertEquals("Bearer at", request.getHeader("Authorization"))
    }
}

class AccountSyncPullTest {
    private val fake = FakeNuvio()

    @After
    fun tearDown() = fake.close()

    @Test
    fun `avanzamenti e libreria del profilo 1, a pagine`() = kotlinx.coroutines.test.runTest {
        fake.on(NuvioClient.PULL_WATCH_PROGRESS, body = """[{"content_id":"tt1","content_type":"movie","video_id":"tt1","position":10,"duration":100,"last_watched":5,"progress_key":"tt1","user_id":"u","extra":1}]""")
        fake.on(NuvioClient.PULL_LIBRARY, body = (1..2).joinToString(",", "[", "]") { """{"content_id":"tt$it","content_type":"series","name":"S$it"}""" })
        fake.on(NuvioClient.PULL_LIBRARY, body = """[{"content_id":"tt9","content_type":"movie"}]""")
        val client = fake.client()

        assertEquals(0.1f, client.watchProgress("at").single().fraction, 0.001f)
        assertEquals(listOf("tt1", "tt2", "tt9"), client.library("at", pageSize = 2).map { it.contentId })

        val bodies = fake.requestsTo(NuvioClient.PULL_LIBRARY).map { it.jsonBody().toString() }
        assertEquals(listOf("""{"p_profile_id":1,"p_limit":2,"p_offset":0}""", """{"p_profile_id":1,"p_limit":2,"p_offset":2}"""), bodies)
        assertEquals("Bearer at", fake.requestsTo(NuvioClient.PULL_WATCH_PROGRESS).single().getHeader("Authorization"))
    }
}
