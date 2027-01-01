package dev.orchard.launcher.model

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.jsonPrimitive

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

/** How far out of focus the wallpaper is behind the Dock: 0 is sharp, behind the apps as well. */
object BlurAmount {
    const val MOST = 50
    const val STEP = 5
    const val DEFAULT = 10
    val choices = (0..MOST step STEP).toList()
}

/** Until version 1.2 there were four blurs, each with a name. */
private object BlurSerializer : KSerializer<Int> {
    override val descriptor = PrimitiveSerialDescriptor("Blur", PrimitiveKind.INT)
    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
    override fun deserialize(decoder: Decoder): Int {
        val stored = (decoder as? JsonDecoder)?.decodeJsonElement()?.jsonPrimitive?.content ?: return decoder.decodeInt()
        val amount = when (stored) {
            "Off" -> 0
            "Medium" -> 20
            "Strong" -> 50
            else -> stored.toIntOrNull() ?: BlurAmount.DEFAULT
        }
        return amount.coerceIn(0, BlurAmount.MOST) / BlurAmount.STEP * BlurAmount.STEP
    }
}

@Immutable
@Serializable
data class LauncherSettings(
    val look: Look = Look.Prism,
    val accent: Accent = Accent.Artwork,
    val topBar: List<BarEntry> = TopBar.Default,
    val barStyle: BarStyle = BarStyle.Clear,
    /** Prism's Dock also shows the apps used last. */
    val dockRecents: Boolean = true,
    /** Prism fills the screen with the artwork of what the highlighted app has on. */
    val appArtwork: Boolean = true,
    /** 5 matches Apple TV; more gives smaller icons, up to [MOST_COLUMNS]. Also the Dock's capacity. */
    val columns: Int = 5,
    val glass: GlassQuality = GlassQuality.Auto,
    /** Id of a built-in wallpaper. */
    val wallpaper: String = "dusk",
    /** One of [BlurAmount.choices]. */
    @Serializable(with = BlurSerializer::class)
    val blur: Int = BlurAmount.DEFAULT,
    /** Fill the screen with a title's artwork while it is focused, instead of always showing [wallpaper]. */
    val dynamicBackground: Boolean = true,
    val showContinueWatching: Boolean = true,
    /** Show other titles an app publishes (its Android TV channels) below Continue Watching. */
    val showChannels: Boolean = true,
    /** Packages whose Top Shelf the user switched off. */
    val mutedShelves: Set<String> = emptySet(),
    val showClock: Boolean = true,
    val clock24h: Boolean = false,
    val showWeather: Boolean = true,
    /** Where to look at the sky; null = where the TV appears to be. */
    val weatherPlace: Place? = null,
    /** Null = as is usual where the TV's language is spoken. */
    val fahrenheit: Boolean? = null,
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
) {
    val usesFahrenheit: Boolean get() = fahrenheit ?: Locale.getDefault().prefersFahrenheit()
    val prism: Boolean get() = look == Look.Prism

    /** How many icons stand next to each other, and how many the Dock holds. Prism's are smaller, so more of them fit. */
    val perRow: Int get() = if (prism) columns + 2 else columns

    companion object {
        const val FEWEST_COLUMNS = 5
        const val MOST_COLUMNS = 8
    }
}
