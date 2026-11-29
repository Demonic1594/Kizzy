/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * Game.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * Game.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class Game(
    val platform: String,
    val small_image: String,
    val large_image: String?,
    val game_title: String,
    /** Real Discord application id for games from Discord's detectable list, null for preset console games. */
    val applicationId: String? = null,
    val aliases: List<String> = emptyList(),
    /** Platform groups from [GamePlatform], used by the platform filter. */
    val platformGroups: List<String> = emptyList(),
)
