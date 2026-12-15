package org.mercurio.client.feature.entry.wiring

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

internal fun dashboardSessionNamespace(instanceKey: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(instanceKey.toByteArray(StandardCharsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and BYTE_MASK) }

private const val BYTE_MASK = 0xFF
