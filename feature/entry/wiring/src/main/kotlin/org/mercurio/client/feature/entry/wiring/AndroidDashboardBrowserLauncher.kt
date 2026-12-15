package org.mercurio.client.feature.entry.wiring

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.mercurio.client.feature.entry.domain.isLoopbackCallbackRedirectUri

/**
 * Opens the dashboard authorize page in the system browser. Only an `https` authorize address
 * with a loopback redirect is ever launched, and the intent carries the browsable category, so a
 * custom URL scheme can never receive the sign-in.
 */
class AndroidDashboardBrowserLauncher(
    private val context: Context,
) : (String) -> Boolean {
    override fun invoke(url: String): Boolean {
        if (!isLaunchableAuthorizeUrl(url)) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        val launchedFromActivity = context is Activity
        if (!launchedFromActivity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launchContext = if (launchedFromActivity) context else context.applicationContext
        return runCatching {
            launchContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun isLaunchableAuthorizeUrl(url: String): Boolean =
        url.startsWith(HTTPS_PREFIX) &&
            Uri.parse(url)
                .getQueryParameter(QUERY_REDIRECT_URI)
                ?.let(::isLoopbackCallbackRedirectUri) == true

    private companion object {
        const val HTTPS_PREFIX = "https://"
        const val QUERY_REDIRECT_URI = "redirect_uri"
    }
}
