package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardSession

class DashboardSessionCodecTest {
    @Test
    fun a_session_round_trips_through_the_storage_codec() {
        val session = session()

        val decoded = DashboardSessionCodec.decode(DashboardSessionCodec.encode(session))

        assertEquals(session, decoded)
    }

    @Test
    fun the_encoded_form_carries_the_session_fields() {
        val encoded = DashboardSessionCodec.encode(session())

        val root = Json.parseToJsonElement(encoded).jsonObject
        assertEquals("synthetic-access", root.getValue("access_token").jsonPrimitive.content)
        assertEquals("synthetic-refresh", root.getValue("refresh_token").jsonPrimitive.content)
        assertEquals(1_893_456_000L, root.getValue("expires_at").jsonPrimitive.long)
        assertEquals("synthetic", root.getValue("provider").jsonPrimitive.content)
        assertEquals("synthetic-user", root.getValue("user_id").jsonPrimitive.content)
        assertEquals("https://gateway.example", root.getValue("dashboard_origin").jsonPrimitive.content)
    }

    @Test
    fun malformed_or_incomplete_encoded_sessions_decode_as_null() {
        val invalid =
            listOf(
                "not json",
                "[]",
                encodedSession(includeOrigin = false),
                encodedSession(expiresAt = "0"),
                encodedSession(origin = "http://gateway.example"),
                encodedSession(accessToken = ""),
            )

        invalid.forEach { encoded ->
            assertFalse("Expected null for $encoded", DashboardSessionCodec.decode(encoded) != null)
        }
        assertNull(DashboardSessionCodec.decode("{}"))
    }

    private fun encodedSession(
        accessToken: String = "a",
        expiresAt: String = "1893456000",
        origin: String = "https://gateway.example",
        includeOrigin: Boolean = true,
    ): String =
        "{\"access_token\":\"$accessToken\",\"refresh_token\":\"r\",\"expires_at\":$expiresAt," +
            "\"provider\":\"p\",\"user_id\":\"u\"" +
            if (includeOrigin) ",\"dashboard_origin\":\"$origin\"}" else "}"

    private fun session(): DashboardSession =
        DashboardSession(
            accessToken = "synthetic-access",
            refreshToken = "synthetic-refresh",
            expiresAtEpochSeconds = 1_893_456_000L,
            provider = "synthetic",
            userId = "synthetic-user",
            dashboardOrigin = "https://gateway.example",
        )
}
