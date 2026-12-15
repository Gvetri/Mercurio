package org.mercurio.client.feature.entry.wiring

import android.app.Activity
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidDashboardBrowserLauncherTest {
    @Test
    fun a_loopback_redirect_authorize_url_opens_the_system_browser_with_the_browsable_category() {
        val application = RuntimeEnvironment.getApplication()
        val launcher = AndroidDashboardBrowserLauncher(application)

        val launched = launcher(AUTHORIZE_URL)

        assertTrue(launched)
        val intent = requireNotNull(shadowOf(application).nextStartedActivity)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals(AUTHORIZE_URL, intent.dataString)
        assertEquals("https", intent.data?.scheme)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun an_activity_context_launches_without_the_new_task_flag() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val launcher = AndroidDashboardBrowserLauncher(activity)

        val launched = launcher(AUTHORIZE_URL)

        assertTrue(launched)
        val intent = requireNotNull(shadowOf(activity).nextStartedActivity)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun a_custom_scheme_or_non_loopback_redirect_is_never_launched() {
        val application = RuntimeEnvironment.getApplication()
        val launcher = AndroidDashboardBrowserLauncher(application)

        REJECTED_URLS.forEach { url ->
            assertFalse("Expected rejection of $url", launcher(url))
        }

        assertNull(shadowOf(application).nextStartedActivity)
    }

    private companion object {
        const val AUTHORIZE_URL =
            "https://gateway.example/auth/native/authorize" +
                "?redirect_uri=http%3A%2F%2F127.0.0.1%3A51234%2Fcallback" +
                "&code_challenge=synthetic-challenge&code_challenge_method=S256&state=synthetic-state"

        val REJECTED_URLS =
            listOf(
                "mercurio://callback",
                "https://gateway.example/auth/native/authorize?redirect_uri=mercurio%3A%2F%2Fcallback&state=s",
                "https://gateway.example/auth/native/authorize?code_challenge=c&code_challenge_method=S256&state=s",
                "https://gateway.example/auth/native/authorize" +
                    "?redirect_uri=http%3A%2F%2Flocalhost%3A8080%2Fcallback&state=s",
                "https://gateway.example/auth/native/authorize" +
                    "?redirect_uri=https%3A%2F%2F127.0.0.1%3A51234%2Fcallback&state=s",
                "http://127.0.0.1:51234/auth/native/authorize" +
                    "?redirect_uri=http%3A%2F%2F127.0.0.1%3A51234%2Fcallback&state=s",
            )
    }
}
