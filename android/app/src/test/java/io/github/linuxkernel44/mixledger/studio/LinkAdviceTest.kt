package io.github.linuxkernel44.mixledger.studio

import io.github.linuxkernel44.mixledger.ui.studio.DomainLink
import io.github.linuxkernel44.mixledger.ui.studio.PLACEHOLDER_LINK_HOST
import io.github.linuxkernel44.mixledger.ui.studio.linkAdvice
import io.github.linuxkernel44.mixledger.ui.studio.normalizeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkAdviceTest {
    @Test fun `hosts are compared without scheme, port, path or case`() {
        assertEquals("studio.example.com", normalizeHost("https://Studio.Example.com:8443/x?y=1"))
        assertEquals("studio.example.com", normalizeHost(" studio.example.com "))
    }

    @Test fun `a verified domain that matches the server is fine`() {
        val advice = linkAdvice("mixledger.davidpallier.fr", "mixledger.davidpallier.fr", DomainLink.Verified, allowed = true)
        assertTrue(advice.ok)
        assertTrue("open in this app" in advice.headline)
    }

    @Test fun `a build made for another domain says links will open in the browser`() {
        val advice = linkAdvice("studio.one.com", "studio.two.com", DomainLink.Verified, allowed = true)
        assertFalse(advice.ok)
        assertTrue("studio.two.com" in advice.headline && "browser" in advice.headline)
        assertTrue("APP_LINK_HOST=studio.two.com" in advice.detail)
    }

    @Test fun `the generic build is named as such`() {
        val advice = linkAdvice(PLACEHOLDER_LINK_HOST, "mixledger.davidpallier.fr", DomainLink.NotApproved, allowed = true)
        assertFalse(advice.ok)
        assertTrue("generic build" in advice.detail)
    }

    @Test fun `a matching domain Android does not use asks for approval`() {
        val advice = linkAdvice("a.com", "A.com:443", DomainLink.NotApproved, allowed = true)
        assertFalse(advice.ok)
        assertTrue("Add link" in advice.detail && "assetlinks.json" in advice.detail)
    }

    @Test fun `a domain the person approved by hand counts as working`() {
        assertTrue(linkAdvice("a.com", "a.com", DomainLink.Approved, allowed = true).ok)
    }

    @Test fun `link opening switched off is reported first`() {
        val advice = linkAdvice("a.com", "a.com", DomainLink.Verified, allowed = false)
        assertFalse(advice.ok)
        assertTrue("off" in advice.headline)
    }

    @Test fun `the generic build never claims links open, even without a server`() {
        val advice = linkAdvice(PLACEHOLDER_LINK_HOST, null, DomainLink.NotApproved, allowed = true)
        assertFalse(advice.ok)
        assertTrue("not tied to a real domain" in advice.headline)
    }

    @Test fun `demo mode and old Android never raise a false alarm`() {
        assertTrue(linkAdvice("a.com", null, DomainLink.Unknown, allowed = true).ok)
        assertTrue(linkAdvice("a.com", "a.com", DomainLink.Unknown, allowed = true).ok)
    }
}
