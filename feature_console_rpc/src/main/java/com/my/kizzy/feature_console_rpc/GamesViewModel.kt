/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * GamesViewModel.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.feature_console_rpc

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.my.kizzy.domain.model.Game
import com.my.kizzy.domain.model.GamePlatform
import com.my.kizzy.domain.model.Resource
import com.my.kizzy.domain.use_case.get_games.GetGamesUseCase
import com.my.kizzy.resources.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class GamesViewModel @Inject constructor(
    private val getGamesUseCase: GetGamesUseCase,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _state: MutableState<GamesState> = mutableStateOf(GamesState.Loading)
    val state: State<GamesState> = _state
    private val games = mutableListOf<Game>()
    val isSearchBarVisible = mutableStateOf(false)
    val selectedPlatform = mutableStateOf<String?>(null)
    /** Platform filters that have at least one game, in [GamePlatform.ALL] order. */
    val availablePlatforms = mutableStateOf<List<String>>(emptyList())
    private var query = ""

    private var searchJob: Job? = null

    init {
        getGames()
    }

    private fun getGames(forceRefresh: Boolean = false) {
        getGamesUseCase(forceRefresh).onEach { result ->
            when (result) {
                is Resource.Success -> {
                    games.clear()
                    games.addAll(result.data ?: emptyList())
                    val present = games.flatMapTo(HashSet()) { it.platformGroups }
                    availablePlatforms.value = GamePlatform.ALL.filter { it in present }
                    applyFilters()
                }

                is Resource.Error -> {
                    _state.value = GamesState.Error(
                        error = result.message ?: context.getString(R.string.unknown_error)
                    )
                }

                is Resource.Loading -> {
                    _state.value = GamesState.Loading
                }
            }
        }.launchIn(viewModelScope)
    }

    fun onUiEvent(uiEvent: UiEvent) {
        when (uiEvent) {
            UiEvent.CloseSearchBar -> isSearchBarVisible.value = false
            UiEvent.OpenSearchBar -> isSearchBarVisible.value = true
            is UiEvent.Search -> onSearch(uiEvent.query)
            is UiEvent.SelectPlatform -> {
                selectedPlatform.value = uiEvent.platform
                applyFilters()
            }
            UiEvent.TryAgain -> getGames(forceRefresh = true)
        }
    }

    private fun onSearch(query: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(500)
            this@GamesViewModel.query = query
            applyFilters()
        }
    }

    private fun applyFilters() {
        val platform = selectedPlatform.value
        val q = query.trim()
        val filtered = games.filter { game ->
            (platform == null || platform in game.platformGroups) &&
                (q.isEmpty() || game.game_title.contains(q, ignoreCase = true) ||
                    game.aliases.any { it.contains(q, ignoreCase = true) })
        }
        _state.value = GamesState.Success(games = filtered)
    }
}
