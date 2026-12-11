package org.mercurio.client.feature.entry.domain

/**
 * Persisted preferences for Appearance → Text: the five type values the reader chooses.
 *
 * A fresh install has saved nothing, so [load] reports the defaults: Plex Sans, Plex Mono,
 * 100 % text, 100 % code and Normal spacing. A value the store cannot resolve — unknown,
 * corrupt, or written by a build whose set no longer names it — loads as the default for that
 * field alone; the remaining fields keep their stored values, and loading never throws.
 */
interface TextSettingsStore {
    /** The five current values, read synchronously so the first composition can already style the app. */
    fun load(): TextSettings

    /** Persist [settings] as the whole five-value selection. */
    fun save(settings: TextSettings)
}
