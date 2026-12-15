package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardAddressesTest {
    @Test
    fun a_hosted_https_origin_is_a_valid_dashboard_origin() {
        assertTrue("https://gateway.example".isValidDashboardOrigin())
        assertTrue("https://gateway.example:8443/sub".isValidDashboardOrigin())
    }

    @Test
    fun a_loopback_http_origin_is_a_valid_dashboard_origin() {
        assertTrue("http://127.0.0.1:51234".isValidDashboardOrigin())
    }

    @Test
    fun an_http_hosted_origin_or_a_trailing_slash_is_not_a_valid_dashboard_origin() {
        assertFalse("http://gateway.example".isValidDashboardOrigin())
        assertFalse("https://gateway.example/".isValidDashboardOrigin())
        assertFalse("https://".isValidDashboardOrigin())
        assertFalse("https:///path".isValidDashboardOrigin())
        assertFalse("https://gateway example".isValidDashboardOrigin())
        assertFalse("http://localhost:51234".isValidDashboardOrigin())
    }

    @Test
    fun a_loopback_callback_redirect_uri_is_accepted_only_with_a_valid_port() {
        assertTrue(isLoopbackCallbackRedirectUri("http://127.0.0.1:51234/callback"))
        assertTrue(isLoopbackCallbackRedirectUri("http://127.0.0.1:1/callback"))
        assertTrue(isLoopbackCallbackRedirectUri("http://127.0.0.1:65535/callback"))
    }

    @Test
    fun a_custom_scheme_or_non_loopback_redirect_uri_is_rejected() {
        assertFalse(isLoopbackCallbackRedirectUri("mercurio://callback"))
        assertFalse(isLoopbackCallbackRedirectUri("https://127.0.0.1:51234/callback"))
        assertFalse(isLoopbackCallbackRedirectUri("http://localhost:51234/callback"))
        assertFalse(isLoopbackCallbackRedirectUri("http://127.0.0.1:0/callback"))
        assertFalse(isLoopbackCallbackRedirectUri("http://127.0.0.1:65536/callback"))
        assertFalse(isLoopbackCallbackRedirectUri("http://127.0.0.1:51234/callback/extra"))
        assertFalse(isLoopbackCallbackRedirectUri("http://127.0.0.1:51234/"))
        assertFalse(isLoopbackCallbackRedirectUri("http://127.0.0.1/callback"))
        assertFalse(isLoopbackCallbackRedirectUri(""))
    }
}
