package com.my.kizzy.domain.detectable

import com.my.kizzy.domain.model.DetectableGame
import java.text.Normalizer

/**
 * Matches an Android app to a game in Discord's detectable list.
 *
 * Desktop Discord matches running executables against the list. Android apps
 * have no executable names, so this uses the two signals an Android app does
 * have, in order:
 * 1. its package name, against the Google Play SKUs Discord links to a game;
 * 2. its display name, against the game's name and aliases, after normalising
 *    case, accents, trademark symbols and punctuation.
 */
class DetectableGameMatcher(games: List<DetectableGame>) {

    private val byPackage: Map<String, DetectableGame>
    private val byName: Map<String, DetectableGame>

    init {
        val packages = HashMap<String, DetectableGame>()
        val names = HashMap<String, DetectableGame>()
        // Entries with an icon win name collisions, since they render better.
        val ordered = games.sortedByDescending { it.iconHash != null }
        for (game in ordered) {
            for (pkg in game.androidPackages) packages.putIfAbsent(pkg, game)
            for (name in listOf(game.name) + game.aliases) {
                val key = normalize(name)
                if (key.length >= MIN_NAME_LENGTH) names.putIfAbsent(key, game)
            }
        }
        byPackage = packages
        byName = names
    }

    fun matchPackage(packageName: String): DetectableGame? = byPackage[packageName]

    fun matchName(appName: String): DetectableGame? = byName[normalize(appName)]

    fun match(packageName: String, appName: String?): DetectableGame? =
        matchPackage(packageName) ?: appName?.let { matchName(it) }

    companion object {
        private const val MIN_NAME_LENGTH = 2
        private val DIACRITICS = Regex("\\p{Mn}+")
        private val NON_ALNUM = Regex("[^a-z0-9]+")

        fun normalize(name: String): String {
            val decomposed = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD)
            return decomposed
                .replace(DIACRITICS, "")
                .replace(NON_ALNUM, " ")
                .trim()
        }
    }
}
