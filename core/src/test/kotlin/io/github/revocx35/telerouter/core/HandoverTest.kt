package io.github.revocx35.telerouter.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoverTest {
    private val cfg = ServerConfig("https://tr.example.com", "trc_" + "a".repeat(40), "0000000a", "Galaxy Watch7")

    @Test fun telerouterSessionNeverLeavesThePhone() {
        val c = Handover.proxyCookies("authentik_proxy_abc=xyz; __Host-telerouter=SESSION; __Host-telerouter-sso=B; other=1")
        assertEquals(mapOf("authentik_proxy_abc" to "xyz", "other" to "1"), c)
        assertEquals(emptyMap<String, String>(), Handover.proxyCookies(null))
        assertEquals(emptyMap<String, String>(), Handover.proxyCookies("bad name=1; =2; novalue"))
    }

    @Test fun setupRoundTrip() {
        val s = Handover.parseSetup(Handover.setup(cfg, mapOf("authentik_proxy_abc" to "xyz")))!!
        assertEquals(cfg, s.server)
        assertEquals(mapOf("authentik_proxy_abc" to "xyz"), s.cookies)
    }

    @Test fun setupRefusesWhatIsntOneHttpsOriginAndADeviceToken() {
        assertNull(Handover.parseSetup(Handover.setup(cfg.copy(baseUrl = "http://tr.example.com"), emptyMap())))
        assertNull(Handover.parseSetup(Handover.setup(cfg.copy(baseUrl = "https://tr.example.com/x"), emptyMap())))
        assertNull(Handover.parseSetup(Handover.setup(cfg.copy(token = "tr_admin"), emptyMap())))
        assertNull(Handover.parseSetup("not json".toByteArray()))
        assertNull(Handover.parseSetup(ByteArray(20000) { 'a'.code.toByte() }))
    }

    @Test fun setupDropsTelerouterCookiesEvenIfSent() {
        val raw = """{"v":1,"base":"https://tr.example.com","token":"${cfg.token}","client_id":"1","name":"W",
            "cookies":{"__Host-telerouter":"S","authentik_proxy_1":"p"}}""".toByteArray()
        assertEquals(mapOf("authentik_proxy_1" to "p"), Handover.parseSetup(raw)!!.cookies)
    }

    @Test fun signInMessages() {
        assertEquals("0000000a", Handover.parseSignInRequest(Handover.signInRequest("0000000a")))
        assertNull(Handover.parseSignInRequest(Handover.signInRequest("")))
        val r = Handover.parseSignIn(Handover.signIn(true, mapOf("a" to "b")))!!
        assertTrue(r.ok); assertEquals(mapOf("a" to "b"), r.cookies)
        assertFalse(Handover.parseSignIn(Handover.signIn(false, emptyMap()))!!.ok)
    }

    @Test fun hostCookiesKeepOnlyTheProxysCookiesForTelerouter() {
        var saved: Map<String, String>? = null
        val c = HostCookies("https://tr.example.com", mapOf("authentik_proxy_1" to "old")) { saved = it }
        assertEquals("authentik_proxy_1=old", c.header("https://tr.example.com/ws/client"))
        assertNull(c.header("https://auth.example.com/"))
        c.save("https://tr.example.com/api/health", "authentik_proxy_1=new; path=/; secure; httponly")
        assertEquals(mapOf("authentik_proxy_1" to "new"), saved)
        c.save("https://tr.example.com/", "__Host-telerouter=SESSION; path=/")
        c.save("https://auth.example.com/", "authentik_session=x; path=/")
        assertEquals(mapOf("authentik_proxy_1" to "new"), c.all())
        c.save("https://tr.example.com/", "authentik_proxy_1=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/")
        assertEquals(emptyMap<String, String>(), saved)
    }

    @Test fun watchHelloSaysWearOs() {
        assertTrue(Protocol.hello("0.1.0", aec = false, platform = Protocol.PLATFORM_WATCH).contains("\"platform\":\"wearos\""))
        assertTrue(Protocol.hello("0.1.0", aec = false).contains("\"platform\":\"android\""))
    }
}
