package ca.newsarchive.core.home

import ca.newsarchive.core.geo.Gazetteer
import ca.newsarchive.core.geo.GeoLevel

/**
 * How much room each home section gets, weighted toward the user's own area: the home city and its
 * province get the most articles and the most per publisher; far-away regions get a short list.
 */
object HomeSizing {
    /** The home place itself or the province/state it is in. */
    fun isLocal(section: HomePlacement.Section, homePlace: String): Boolean {
        if (section !is HomePlacement.Place) return false
        if (section.code == homePlace) return true
        val depth = Gazetteer.get(section.code)?.level?.depth ?: return false
        return depth >= GeoLevel.REGION.depth && Gazetteer.isAncestor(section.code, homePlace)
    }

    /** Articles shown on the home page for [section]. */
    fun size(section: HomePlacement.Section, homePlace: String): Int = when (section) {
        is HomePlacement.Place -> when {
            section.code == homePlace -> 8
            isLocal(section, homePlace) -> 6
            Gazetteer.isAncestor(section.code, homePlace) -> 5          // home country
            RegionSources.ruleFor(section.code) != null -> 4             // US, Europe, China, Asia
            Gazetteer.get(section.code)?.level == GeoLevel.CONTINENT -> 3 // Africa, Middle East, Latin America, Oceania
            else -> 4
        }
        is HomePlacement.Updated -> 5
        else -> 4
    }

    /** Most articles one publisher may have in [section]: 3 in local sections, 2 elsewhere. */
    fun publisherCap(section: HomePlacement.Section, homePlace: String): Int = if (isLocal(section, homePlace)) 3 else 2
}
