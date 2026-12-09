package io.github.linuxkernel44.mixledger.data

import io.github.linuxkernel44.mixledger.data.net.ServerUrlResult
import io.github.linuxkernel44.mixledger.data.net.normalizeServerUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlTest {
    private fun ok(input: String, cleartext: Boolean = false) = (normalizeServerUrl(input, cleartext) as ServerUrlResult.Ok).url.toString()
    private fun invalid(input: String, cleartext: Boolean = false) = normalizeServerUrl(input, cleartext) is ServerUrlResult.Invalid

    @Test fun `a bare domain gets https`() = assertEquals("https://mixledger.example.com/", ok("mixledger.example.com"))

    @Test fun `paths queries and trailing slashes are dropped`() {
        assertEquals("https://mixledger.example.com/", ok("  https://mixledger.example.com/c/?x=1#top "))
        assertEquals("https://mixledger.example.com:8443/", ok("mixledger.example.com:8443/api"))
    }

    @Test fun `plain http is refused in release and allowed for local dev`() {
        assertTrue(invalid("http://mixledger.example.com"))
        assertEquals("http://10.0.2.2:8000/", ok("http://10.0.2.2:8000", cleartext = true))
        assertEquals("http://localhost:8000/", ok("http://localhost:8000", cleartext = true))
    }

    @Test fun `junk is rejected with a reason`() {
        assertTrue(invalid(""))
        assertTrue(invalid("   "))
        assertTrue(invalid("not a url"))
        assertTrue(invalid("https://user:pw@mixledger.example.com"))
        assertTrue(invalid("mixledger")) // no dot: probably a typo
        assertTrue(invalid("https://"))
    }
}
