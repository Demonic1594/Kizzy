/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * GetGamesUseCase.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.domain.use_case.get_games

import com.my.kizzy.domain.model.DetectableGame
import com.my.kizzy.domain.model.Game
import com.my.kizzy.domain.model.GamePlatform
import com.my.kizzy.domain.model.Resource
import com.my.kizzy.domain.repository.DetectableGamesRepository
import com.my.kizzy.domain.repository.KizzyRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.IOException
import javax.inject.Inject

/**
 * Loads every game the Games screen can show: Kizzy's console presets plus
 * Discord's full detectable games list. Either source may fail on its own;
 * this only reports an error when both do.
 */
class GetGamesUseCase @Inject constructor(
    private val kizzyRepository: KizzyRepository,
    private val detectableGamesRepository: DetectableGamesRepository,
) {
    operator fun invoke(forceRefresh: Boolean = false): Flow<Resource<List<Game>>> = flow {
        emit(Resource.Loading())
        val (console, detectable) = coroutineScope {
            val console = async { runCatching { kizzyRepository.getGames() } }
            val detectable = async {
                runCatching { detectableGamesRepository.getDetectableGames(forceRefresh) }
            }
            console.await() to detectable.await()
        }
        val games = console.getOrNull().orEmpty().map { it.withConsolePlatform() } +
            detectable.getOrNull().orEmpty()
                .map { it.toGame() }
                .sortedBy { it.game_title.lowercase() }
        if (games.isEmpty()) {
            val error = detectable.exceptionOrNull() ?: console.exceptionOrNull()
            emit(
                Resource.Error(
                    if (error == null || error is IOException)
                        "Couldn't reach server. Check your internet connection."
                    else error.localizedMessage ?: "An unexpected error occurred"
                )
            )
        } else {
            emit(Resource.Success(games))
        }
    }
}

private fun Game.withConsolePlatform(): Game = copy(
    platformGroups = listOf(
        if (platform.contains("xbox", ignoreCase = true)) GamePlatform.XBOX else GamePlatform.NINTENDO
    )
)

fun DetectableGame.toGame(): Game = Game(
    platform = platforms.firstOrNull() ?: "",
    small_image = "",
    large_image = imageUrl,
    game_title = name,
    applicationId = id,
    aliases = aliases,
    platformGroups = platforms,
)
