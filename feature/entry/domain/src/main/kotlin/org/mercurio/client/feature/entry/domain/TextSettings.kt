package org.mercurio.client.feature.entry.domain

/**
 * The prose family the reader picks in Appearance → Text.
 *
 * The choice replaces the family of the display, headline, title and body roles. Functional
 * roles keep a monospaced family through [CodeFont], and no choice ever fetches a font: the
 * bundled Plex families and the platform families are the whole set.
 */
enum class TextFont(
    val persistedKey: String,
) {
    /** IBM Plex Sans: the approved default prose family. */
    PlexSans("plex-sans"),

    /** IBM Plex Mono for prose, for readers who prefer the terminal face. */
    PlexMono("plex-mono"),

    /** The platform sans family. */
    SystemSans("system-sans"),
    ;

    companion object {
        /** The choice stored under [key], or null when the key names no known family. */
        fun fromPersistedKey(key: String?): TextFont? = entries.firstOrNull { font -> font.persistedKey == key }
    }
}

/**
 * The monospaced family the reader picks for code: code blocks, inline code and the functional
 * label roles. Both choices stay monospaced, so the terminal voice of functional text survives
 * every choice, and no choice ever fetches a font.
 */
enum class CodeFont(
    val persistedKey: String,
) {
    /** IBM Plex Mono: the approved default code family. */
    PlexMono("plex-mono"),

    /** The platform monospace family. */
    SystemMono("system-mono"),
    ;

    companion object {
        /** The choice stored under [key], or null when the key names no known family. */
        fun fromPersistedKey(key: String?): CodeFont? = entries.firstOrNull { font -> font.persistedKey == key }
    }
}

/**
 * The text-size step for prose: one of the five approved percentages of the designed role sizes.
 */
enum class TextScale(
    val persistedKey: String,
    val percent: Int,
) {
    Ninety(persistedKey = "90", percent = 90),
    Hundred(persistedKey = "100", percent = 100),
    OneHundredTwelve(persistedKey = "112", percent = 112),
    OneHundredTwentyFive(persistedKey = "125", percent = 125),
    OneHundredForty(persistedKey = "140", percent = 140),
    ;

    /** The size and line-height multiplier the step applies to every role. */
    val factor: Float get() = percent / 100f

    companion object {
        /** The step stored under [key], or null when the key names no known step. */
        fun fromPersistedKey(key: String?): TextScale? = entries.firstOrNull { step -> step.persistedKey == key }
    }
}

/**
 * The code-size step: one of the four approved percentages of the code role. It multiplies the
 * code style alone; prose keeps [TextScale].
 */
enum class CodeScale(
    val persistedKey: String,
    val percent: Int,
) {
    Ninety(persistedKey = "90", percent = 90),
    Hundred(persistedKey = "100", percent = 100),
    OneHundredTwelve(persistedKey = "112", percent = 112),
    OneHundredTwentyFive(persistedKey = "125", percent = 125),
    ;

    /** The size and line-height multiplier the step applies to the code style. */
    val factor: Float get() = percent / 100f

    companion object {
        /** The step stored under [key], or null when the key names no known step. */
        fun fromPersistedKey(key: String?): CodeScale? = entries.firstOrNull { step -> step.persistedKey == key }
    }
}

/**
 * The prose spacing step. Each choice names its line-height ratio and paragraph gap, measured at
 * the body role; [lineHeightScale] is that ratio against the designed Normal ratio, so Normal
 * keeps every body and title role at its designed line height and the other steps move the
 * prose roles by one tenth. Display and headline roles keep their designed ratios at every step.
 */
enum class TextSpacing(
    val persistedKey: String,
    val lineHeightRatio: Float,
    val lineHeightScale: Float,
    val paragraphGapDp: Int,
) {
    /** 1.35 line-height ratio and a 4 dp paragraph gap. */
    Compact(persistedKey = "compact", lineHeightRatio = 1.35f, lineHeightScale = 0.9f, paragraphGapDp = 4),

    /** 1.50 line-height ratio and an 8 dp paragraph gap: the designed default. */
    Normal(persistedKey = "normal", lineHeightRatio = 1.50f, lineHeightScale = 1.0f, paragraphGapDp = 8),

    /** 1.65 line-height ratio and a 12 dp paragraph gap. */
    Relaxed(persistedKey = "relaxed", lineHeightRatio = 1.65f, lineHeightScale = 1.1f, paragraphGapDp = 12),
    ;

    companion object {
        /** The step stored under [key], or null when the key names no known step. */
        fun fromPersistedKey(key: String?): TextSpacing? = entries.firstOrNull { step -> step.persistedKey == key }
    }
}

/**
 * The five persisted values of Appearance → Text. The defaults are Plex Sans, Plex Mono,
 * 100 % text, 100 % code and Normal spacing, and they reproduce the sixteen-role type contract
 * exactly.
 */
data class TextSettings(
    val textFont: TextFont = TextFont.PlexSans,
    val codeFont: CodeFont = CodeFont.PlexMono,
    val textScale: TextScale = TextScale.Hundred,
    val codeScale: CodeScale = CodeScale.Hundred,
    val spacing: TextSpacing = TextSpacing.Normal,
) {
    /** True when every value sits at its default, so the reset action has nothing to restore. */
    val isDefault: Boolean get() = this == TextSettings()
}
