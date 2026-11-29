package com.my.kizzy.domain.model

import kotlinx.serialization.Serializable

/**
 * A game (or app) from Discord's detectable applications list
 * (`GET /applications/detectable`), trimmed to the fields Kizzy uses.
 *
 * Discord detects these on desktop by executable name, and on consoles and
 * stores through linked SKUs (Steam, PlayStation, Xbox, Epic, Google Play...).
 * The [id] is the game's real Discord application id, so a presence sent with
 * it shows up on the profile as that actual game.
 */
@Serializable
data class DetectableGame(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val iconHash: String? = null,
    val coverHash: String? = null,
    /** Platform groups this game is detectable on, see [GamePlatform]. */
    val platforms: List<String> = emptyList(),
    /** Google Play package names Discord links to this game. */
    val androidPackages: List<String> = emptyList(),
) {
    val iconUrl: String?
        get() = iconHash?.let { "https://cdn.discordapp.com/app-icons/$id/$it.png?size=256" }

    val coverUrl: String?
        get() = coverHash?.let { "https://cdn.discordapp.com/app-icons/$id/$it.png?size=512" }

    /** Best image to show for this game: the icon, else the cover. */
    val imageUrl: String?
        get() = iconUrl ?: coverUrl
}

/** Platform groups used for filtering. Values are stored in [DetectableGame.platforms]. */
object GamePlatform {
    const val PC = "PC"
    const val PLAYSTATION = "PlayStation"
    const val XBOX = "Xbox"
    const val NINTENDO = "Nintendo"
    const val MOBILE = "Mobile"

    val ALL = listOf(PC, PLAYSTATION, XBOX, NINTENDO, MOBILE)

    /** Maps a Discord `third_party_skus[].distributor` value to a platform group. */
    fun fromDistributor(distributor: String): String? = when (distributor.lowercase()) {
        "playstation" -> PLAYSTATION
        "xbox", "microsoft" -> XBOX
        "google_play" -> MOBILE
        "nintendo" -> NINTENDO
        "steam", "epic", "gog", "origin", "uplay", "battlenet",
        "discord", "glyph", "nvidia_gdn_app", "twitch", "roblox" -> PC
        else -> null
    }
}
