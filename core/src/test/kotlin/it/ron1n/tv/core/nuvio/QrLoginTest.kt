package it.ron1n.tv.core.nuvio

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrLoginTest {
    private val fake = FakeNuvio()

    @After
    fun tearDown() = fake.close()

    private val start = """[{"device_code":"dev-1","user_code":"ABCD-1234","verification_uri":"https://nuvio.tv/link",
        "verification_uri_complete":"https://nuvio.tv/link?code=ABCD-1234","expires_at":"2099-01-01T00:00:00.123456+00:00",
        "poll_interval_seconds":1}]"""

    @Test
    fun `QR approvato porta alla sessione`() = runTest {
        fake.on(NuvioClient.START_DEVICE_LOGIN, body = start)
        fake.on(NuvioClient.POLL_TV_LOGIN, body = """[{"status":"pending"}]""")
        fake.on(NuvioClient.POLL_TV_LOGIN, body = """[{"status":"approved"}]""")
        fake.on(NuvioClient.EXCHANGE_TV_LOGIN, body = TOKENS_JSON)

        val states = QrLogin(fake.client(), nowMs = { 1_000L }, newNonce = { "nonce-1" }).run("Salotto").toList()

        assertEquals(QrLoginState.Starting, states[0])
        val waiting = states[1] as QrLoginState.Waiting
        assertEquals("https://nuvio.tv/link?code=ABCD-1234", waiting.url)
        assertEquals("ABCD-1234", waiting.userCode)
        val signedIn = states.last() as QrLoginState.SignedIn
        assertEquals("at-1", signedIn.session.accessToken)
        assertEquals("rt-1", signedIn.session.refreshToken)
        assertEquals("user-1", signedIn.session.userId)
        assertEquals(1_000L + 3_600_000L, signedIn.session.expiresAtMs)

        val startReq = fake.requestsTo(NuvioClient.START_DEVICE_LOGIN).single()
        assertEquals(ANON_KEY, startReq.getHeader("apikey"))
        val startBody = startReq.jsonBody()
        assertEquals("nonce-1", startBody["p_device_nonce"]!!.jsonPrimitive.content)
        assertEquals("https://nuvio.tv/link", startBody["p_redirect_base_url"]!!.jsonPrimitive.content)
        assertEquals("tv", startBody["p_device_type"]!!.jsonPrimitive.content)
        assertEquals("Salotto", startBody["p_device_name"]!!.jsonPrimitive.content)

        val polls = fake.requestsTo(NuvioClient.POLL_TV_LOGIN)
        assertEquals(2, polls.size)
        val pollBody = polls.first().jsonBody()
        assertEquals("dev-1", pollBody["p_code"]!!.jsonPrimitive.content)
        assertEquals("nonce-1", pollBody["p_device_nonce"]!!.jsonPrimitive.content)

        val exchange = fake.requestsTo(NuvioClient.EXCHANGE_TV_LOGIN).single().jsonBody()
        assertEquals("dev-1", exchange["code"]!!.jsonPrimitive.content)
        assertEquals("nonce-1", exchange["device_nonce"]!!.jsonPrimitive.content)
    }

    @Test
    fun `senza start_device_login_session ripiega sul login TV classico`() = runTest {
        fake.on(
            NuvioClient.START_DEVICE_LOGIN, code = 404,
            body = """{"code":"PGRST202","message":"Could not find the function public.start_device_login_session(p_device_nonce)"}""",
        )
        fake.on(
            NuvioClient.START_TV_LOGIN,
            body = """[{"code":"TV-42","web_url":"https://nuvio.tv/tv-login?code=TV-42","expires_at":"2099-01-01T00:00:00Z","poll_interval_seconds":3}]""",
        )
        fake.on(NuvioClient.POLL_TV_LOGIN, body = """[{"status":"cancelled"}]""")

        val states = QrLogin(fake.client(), nowMs = { 0L }, newNonce = { "n" }).run("Salotto").toList()

        val waiting = states[1] as QrLoginState.Waiting
        assertEquals("https://nuvio.tv/tv-login?code=TV-42", waiting.url)
        assertEquals("TV-42", waiting.userCode)
        assertEquals(QrLoginState.Ended("cancelled"), states.last())
        val legacyBody = fake.requestsTo(NuvioClient.START_TV_LOGIN).single().jsonBody()
        assertEquals("https://nuvio.tv/tv-login", legacyBody["p_redirect_base_url"]!!.jsonPrimitive.content)
        assertEquals("TV-42", fake.requestsTo(NuvioClient.POLL_TV_LOGIN).single().jsonBody()["p_code"]!!.jsonPrimitive.content)
    }

    @Test
    fun `QR scaduto sul server`() = runTest {
        fake.on(NuvioClient.START_DEVICE_LOGIN, body = start)
        fake.on(NuvioClient.POLL_TV_LOGIN, body = """[{"status":"expired"}]""")

        val states = QrLogin(fake.client(), nowMs = { 0L }, newNonce = { "n" }).run(null).toList()

        assertEquals(QrLoginState.Expired, states.last())
        assertTrue(fake.requestsTo(NuvioClient.EXCHANGE_TV_LOGIN).isEmpty())
    }

    @Test
    fun `QR scaduto in locale senza chiedere al server`() = runTest {
        fake.on(NuvioClient.START_DEVICE_LOGIN, body = start.replace("2099-01-01T00:00:00.123456+00:00", "2020-01-01T00:00:00Z"))

        val states = QrLogin(fake.client(), nowMs = { System.currentTimeMillis() }, newNonce = { "n" }).run(null).toList()

        assertEquals(QrLoginState.Expired, states.last())
        assertTrue(fake.requestsTo(NuvioClient.POLL_TV_LOGIN).isEmpty())
    }

    @Test
    fun `errore del server diventa Failed`() = runTest {
        fake.on(NuvioClient.START_DEVICE_LOGIN, code = 500, body = """{"message":"boom"}""")

        val last = QrLogin(fake.client(), newNonce = { "n" }).run(null).toList().last()

        assertTrue(last is QrLoginState.Failed)
    }

    @Test
    fun `nonce di 24 byte in base64url`() {
        val nonce = generateDeviceNonce()
        assertEquals(32, nonce.length)
        assertTrue(nonce.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun `date di Supabase`() {
        assertEquals(0L, parseTimestampMs("1970-01-01T00:00:00+00:00"))
        assertEquals(1_500L, parseTimestampMs("1970-01-01T00:00:01.5Z"))
        assertEquals(null, parseTimestampMs("domani"))
    }
}
