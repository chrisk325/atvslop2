package dev.orchard.launcher.data

import androidx.annotation.DrawableRes
import dev.orchard.launcher.R
import dev.orchard.launcher.model.Wallpaper
import dev.orchard.launcher.model.Wallpaper.Group.Nature
import dev.orchard.launcher.model.Wallpaper.Group.Original
import dev.orchard.launcher.model.Wallpaper.Group.Silk
import dev.orchard.launcher.model.Wallpaper.Group.Space

/** The pictures that come with the launcher. Where the photographs are from and their licences: licenses/WALLPAPERS.md. */
internal class Picture(id: String, name: String, group: Wallpaper.Group, credit: String, @DrawableRes val resource: Int) {
    val wallpaper = Wallpaper(id, name, group, credit)

    companion object {
        private const val PAINTED = "Painted for Orchard."

        private fun photo(id: String, name: String, group: Wallpaper.Group, by: String, @DrawableRes resource: Int) =
            Picture(id, name, group, "Photo by $by.", resource)

        /** The first one also stands in for ids this version does not know. */
        val all = listOf(
            Picture("dusk", "Dusk", Original, PAINTED, R.drawable.wallpaper_dusk),
            Picture("ocean", "Ocean", Original, PAINTED, R.drawable.wallpaper_ocean),
            Picture("aurora", "Aurora", Original, PAINTED, R.drawable.wallpaper_aurora),
            Picture("dunes", "Dunes", Original, PAINTED, R.drawable.wallpaper_dunes),
            Picture("bloom", "Bloom", Original, PAINTED, R.drawable.wallpaper_bloom),
            Picture("graphite", "Graphite", Original, PAINTED, R.drawable.wallpaper_graphite),

            Picture("tide", "Tide", Silk, PAINTED, R.drawable.wallpaper_tide),
            Picture("ember", "Ember", Silk, PAINTED, R.drawable.wallpaper_ember),
            Picture("iris", "Iris", Silk, PAINTED, R.drawable.wallpaper_iris),
            Picture("mint", "Mint", Silk, PAINTED, R.drawable.wallpaper_mint),
            Picture("midnight", "Midnight", Silk, PAINTED, R.drawable.wallpaper_midnight),
            Picture("opal", "Opal", Silk, PAINTED, R.drawable.wallpaper_opal),

            photo("valley", "Yosemite Valley", Nature, "Aniket Deole", R.drawable.wallpaper_valley),
            photo("halfdome", "Half Dome at Night", Nature, "Ian Beckley", R.drawable.wallpaper_halfdome),
            photo("dolomites", "Dolomites", Nature, "Benjamin Voros", R.drawable.wallpaper_dolomites),
            photo("canyon", "Grand Canyon", Nature, "Jad Limcaco", R.drawable.wallpaper_canyon),
            photo("antelope", "Antelope Canyon", Nature, "Ashim D’Silva", R.drawable.wallpaper_antelope),
            photo("monument", "Monument Valley", Nature, "Jasper van der Meij", R.drawable.wallpaper_monument),
            photo("northern", "Northern Lights", Nature, "Brendon Porter and Ryan Gorley", R.drawable.wallpaper_northern),
            photo("seaarch", "Sea Arch", Nature, "Brendon Porter and Ryan Gorley", R.drawable.wallpaper_seaarch),
            photo("pier", "Sunset Pier", Nature, "Paul Carmona", R.drawable.wallpaper_pier),
            photo("shore", "Shoreline", Nature, "Nattu Adnan", R.drawable.wallpaper_shore),
            photo("jellyfish", "Jellyfish", Nature, "NG", R.drawable.wallpaper_jellyfish),
            photo("loch", "Mountain Lake", Nature, "Sean Afnan", R.drawable.wallpaper_loch),
            photo("meadow", "Meadow", Nature, "Peter Thomas", R.drawable.wallpaper_meadow),
            photo("fern", "Fern", Nature, "Nick Cooper", R.drawable.wallpaper_fern),
            photo("dahlia", "Dahlia", Nature, "TJ Holowaychuk", R.drawable.wallpaper_dahlia),
            photo("footprints", "Footprints", Nature, "David Emrich", R.drawable.wallpaper_footprints),
            photo("bluedunes", "Desert Sky", Nature, "Jared Evans", R.drawable.wallpaper_bluedunes),
            photo("trestle", "Trestle Bridge", Nature, "Tony Webster", R.drawable.wallpaper_trestle),

            photo("earth", "Earth at Night", Space, "NASA", R.drawable.wallpaper_earth),
            photo("bubble", "Bubble Nebula", Space, "NASA", R.drawable.wallpaper_bubble),
            photo("nebula", "Carina Nebula", Space, "NASA", R.drawable.wallpaper_nebula),
            photo("moon", "Lunar Surface", Space, "NASA", R.drawable.wallpaper_moon),
            photo("supermoon", "Full Moon", Space, "Tim McCartney", R.drawable.wallpaper_supermoon),
            photo("eclipse", "Lunar Eclipse", Space, "Jake Hills", R.drawable.wallpaper_eclipse),
            photo("startrails", "Star Trails", Space, "Ahmadreza Sajadi", R.drawable.wallpaper_startrails),
        )
    }
}
