package com.my.kizzy.data.remote

import com.my.kizzy.domain.model.DetectableGame
import com.my.kizzy.domain.model.GamePlatform
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One entry of `GET https://discord.com/api/v9/applications/detectable`.
 * Only the fields Kizzy needs are declared; the client's Json ignores the rest.
 */
@Serializable
data class DetectableResponse(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("aliases") val aliases: List<String>? = null,
    @SerialName("icon_hash") val iconHash: String? = null,
    @SerialName("cover_image_hash") val coverImageHash: String? = null,
    @SerialName("executables") val executables: List<Executable>? = null,
    @SerialName("third_party_skus") val thirdPartySkus: List<ThirdPartySku>? = null,
) {
    @Serializable
    data class Executable(
        @SerialName("name") val name: String? = null,
        @SerialName("os") val os: String? = null,
    )

    @Serializable
    data class ThirdPartySku(
        @SerialName("distributor") val distributor: String,
        @SerialName("id") val id: String? = null,
    )
}

fun DetectableResponse.toDetectableGame(): DetectableGame {
    val platforms = LinkedHashSet<String>()
    if (!executables.isNullOrEmpty()) platforms.add(GamePlatform.PC)
    thirdPartySkus?.forEach { sku -> GamePlatform.fromDistributor(sku.distributor)?.let(platforms::add) }
    return DetectableGame(
        id = id,
        name = name,
        aliases = aliases.orEmpty().filter { it.isNotBlank() },
        iconHash = iconHash,
        coverHash = coverImageHash,
        platforms = platforms.toList(),
        androidPackages = thirdPartySkus.orEmpty()
            .filter { it.distributor == "google_play" }
            .mapNotNull { it.id?.takeIf(String::isNotBlank) },
    )
}
