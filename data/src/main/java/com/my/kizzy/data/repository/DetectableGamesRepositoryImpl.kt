package com.my.kizzy.data.repository

import android.content.Context
import com.my.kizzy.data.remote.ApiService
import com.my.kizzy.data.remote.DetectableResponse
import com.my.kizzy.data.remote.toDetectableGame
import com.my.kizzy.domain.interfaces.Logger
import com.my.kizzy.domain.model.DetectableGame
import com.my.kizzy.domain.repository.DetectableGamesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads Discord's detectable games list and keeps a trimmed copy in the
 * app's files directory, so the list is downloaded at most once a day and the
 * app detection service can match games without going online.
 */
@Singleton
class DetectableGamesRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val json: Json,
    private val logger: Logger,
    @ApplicationContext private val context: Context,
) : DetectableGamesRepository {

    @Serializable
    private data class Cache(
        val etag: String? = null,
        val fetchedAt: Long = 0,
        val games: List<DetectableGame> = emptyList(),
    )

    private val mutex = Mutex()
    private var memory: Cache? = null
    private val cacheFile get() = File(context.filesDir, CACHE_FILE)

    override suspend fun getDetectableGames(forceRefresh: Boolean): List<DetectableGame> =
        mutex.withLock {
            val cached = memory ?: readCache()?.also { memory = it }
            val fresh = cached != null && cached.games.isNotEmpty() &&
                System.currentTimeMillis() - cached.fetchedAt < MAX_AGE_MS
            if (fresh && !forceRefresh) return@withLock cached!!.games

            val etag = cached?.etag.takeIf { cached?.games?.isNotEmpty() == true }
            val result = runCatching { download(etag) }
                .onFailure { logger.e(TAG, "Couldn't download detectable games: ${it.message}") }
            val downloaded = result.getOrNull()
            when {
                result.isSuccess && downloaded == null && cached != null -> {
                    val touched = cached.copy(fetchedAt = System.currentTimeMillis())
                    memory = touched
                    writeCache(touched)
                    touched.games
                }
                downloaded != null -> {
                    memory = downloaded
                    writeCache(downloaded)
                    downloaded.games
                }
                // Download failed: a stale list beats no list.
                cached != null && cached.games.isNotEmpty() -> cached.games
                else -> throw java.io.IOException("Couldn't download Discord's games list")
            }
        }

    override suspend fun getCachedDetectableGames(): List<DetectableGame> = mutex.withLock {
        (memory ?: readCache()?.also { memory = it })?.games.orEmpty()
    }

    /** Returns a new [Cache], or null when the server answered 304 Not Modified. */
    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun download(etag: String?): Cache? {
        val response: HttpResponse = api.getDetectableGames(etag).getOrThrow()
        if (response.status == HttpStatusCode.NotModified) return null
        check(response.status == HttpStatusCode.OK) { "HTTP ${response.status.value}" }
        val gzipped = response.headers[HttpHeaders.ContentEncoding]?.contains("gzip", true) == true
        val body = response.bodyAsChannel().toInputStream()
        val games = withContext(Dispatchers.IO) {
            (if (gzipped) GZIPInputStream(body) else body).use { stream: InputStream ->
                json.decodeFromStream<List<DetectableResponse>>(stream)
            }.map { it.toDetectableGame() }
        }
        logger.d(TAG, "Downloaded ${games.size} detectable games")
        return Cache(
            etag = response.headers[HttpHeaders.ETag],
            fetchedAt = System.currentTimeMillis(),
            games = games,
        )
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun readCache(): Cache? = withContext(Dispatchers.IO) {
        val file = cacheFile
        if (!file.exists()) return@withContext null
        runCatching { file.inputStream().buffered().use { json.decodeFromStream<Cache>(it) } }
            .onFailure {
                logger.e(TAG, "Detectable games cache is unreadable, deleting it: ${it.message}")
                file.delete()
            }
            .getOrNull()
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun writeCache(cache: Cache) = withContext(Dispatchers.IO) {
        runCatching {
            // Write to a temp file first so a crash never leaves a half-written cache.
            val tmp = File(context.filesDir, "$CACHE_FILE.tmp")
            tmp.outputStream().buffered().use { json.encodeToStream(cache, it) }
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.delete()
                tmp.renameTo(cacheFile)
            }
        }.onFailure { logger.e(TAG, "Couldn't save detectable games cache: ${it.message}") }
    }

    private companion object {
        const val TAG = "DetectableGames"
        const val CACHE_FILE = "detectable_games.json"
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
    }
}
