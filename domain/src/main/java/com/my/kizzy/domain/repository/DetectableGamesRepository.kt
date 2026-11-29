package com.my.kizzy.domain.repository

import com.my.kizzy.domain.model.DetectableGame

interface DetectableGamesRepository {
    /**
     * Returns Discord's detectable games list. Served from a local cache when
     * it is fresh, otherwise downloaded and cached. Falls back to a stale cache
     * when the download fails, and throws only when neither is available.
     */
    suspend fun getDetectableGames(forceRefresh: Boolean = false): List<DetectableGame>

    /** Returns whatever is cached, without touching the network. Empty if nothing is cached. */
    suspend fun getCachedDetectableGames(): List<DetectableGame>
}
