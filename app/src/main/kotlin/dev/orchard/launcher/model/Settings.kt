package dev.orchard.launcher.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class GlassQuality {
    /** Liquid where the GPU and Android version can take it, Frosted elsewhere. */
    Auto,

    /** Refraction and specular edges via Kyant0's Backdrop shaders. Android 13+. */
    Liquid,

    /** Pre-blurred glass without refraction. Looks right everywhere and costs next to nothing. */
    Frosted,

    /** Flat translucent panels, for the weakest boxes. */
    Reduced,
}

/** How far out of focus the wallpaper is behind the Dock. */
enum class BackgroundBlur {
    /** Sharp behind the apps as well. */
    Off, Light, Medium, Strong
}

@Immutable
@Serializable
data class LauncherSettings(
    /** 5 matches Apple TV; 6 gives smaller icons. Also the Dock's capacity. */
    val columns: Int = 5,
    val glass: GlassQuality = GlassQuality.Auto,
    /** Id of a built-in wallpaper. */
    val wallpaper: String = "dusk",
    val blur: BackgroundBlur = BackgroundBlur.Light,
    /** Fill the screen with a title's artwork while it is focused, instead of always showing [wallpaper]. */
    val dynamicBackground: Boolean = true,
    val showContinueWatching: Boolean = true,
    /** Show other titles an app publishes (its Android TV channels) below Continue Watching. */
    val showChannels: Boolean = true,
    /** Packages whose Top Shelf the user switched off. */
    val mutedShelves: Set<String> = emptySet(),
    val showClock: Boolean = true,
    val clock24h: Boolean = false,
    val iconTilt: Boolean = true,
    val reduceMotion: Boolean = false,
    val navigationSounds: Boolean = true,
    /** Minutes until the screensaver; 0 = never. */
    val screensaverMinutes: Int = 5,
    /** Take over the Home button through the accessibility service. */
    val homeButtonOverride: Boolean = true,
    /** Pressing Back twice on Home opens the App Switcher. */
    val doubleBackSwitcher: Boolean = true,
    /** Key code of the remote button that opens the App Switcher; 0 = none. */
    val switcherButton: Int = 0,
    val onboardingDone: Boolean = false,
)
