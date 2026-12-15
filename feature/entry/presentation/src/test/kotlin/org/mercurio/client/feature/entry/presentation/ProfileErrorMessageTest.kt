package org.mercurio.client.feature.entry.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfileErrorMessageTest {
    @Test
    fun profile_not_served_has_its_own_plain_message_distinct_from_authentication_failure() {
        assertEquals(
            "This profile is not served on this gateway.",
            copy(R.string.error_profile_not_served),
        )
        assertEquals(
            "Invalid profile name. Use lowercase letters, digits, hyphens, or underscores.",
            copy(R.string.error_invalid_profile_name),
        )
        assertNotEquals(copy(R.string.error_authentication_failed), copy(R.string.error_profile_not_served))
        assertNotEquals(copy(R.string.gateway_error_credential), copy(R.string.error_profile_not_served))
        assertEquals(R.string.error_profile_not_served, EntryErrorCategory.PROFILE_NOT_SERVED.messageRes)
        assertEquals(R.string.error_invalid_profile_name, EntryErrorCategory.INVALID_PROFILE_NAME.messageRes)
    }
}
