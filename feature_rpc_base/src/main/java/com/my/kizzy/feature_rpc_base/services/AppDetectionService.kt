/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * AppDetectionService.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

@file:Suppress("DEPRECATION")

package com.my.kizzy.feature_rpc_base.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
import android.os.Build
import android.os.IBinder
import com.blankj.utilcode.util.AppUtils
import com.my.kizzy.data.rpc.KizzyRPC
import com.my.kizzy.data.rpc.RpcImage
import com.my.kizzy.domain.detectable.DetectableGameMatcher
import com.my.kizzy.domain.model.DetectableGame
import com.my.kizzy.domain.repository.DetectableGamesRepository
import com.my.kizzy.domain.model.rpc.RpcButtons
import com.my.kizzy.feature_rpc_base.Constants
import com.my.kizzy.feature_rpc_base.setLargeIcon
import com.my.kizzy.preference.Prefs
import com.my.kizzy.resources.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.SortedMap
import java.util.TreeMap
import javax.inject.Inject

@AndroidEntryPoint
class AppDetectionService : Service() {

    @Inject
    lateinit var kizzyRPC: KizzyRPC

    @Inject
    lateinit var scope: CoroutineScope

    @Inject
    lateinit var notificationBuilder: Notification.Builder

    @Inject
    lateinit var notificationManager: NotificationManager

    @Inject
    lateinit var detectableGamesRepository: DetectableGamesRepository

    /** Null until Discord's games list has loaded, or if it couldn't be loaded. */
    @Volatile
    private var gameMatcher: DetectableGameMatcher? = null

    private lateinit var pendingIntent: PendingIntent

    private lateinit var restartPendingIntent: PendingIntent

    private var runningPackage = ""
    private var runningAutoDetect = false
    override fun onBind(intent: Intent): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Constants.ACTION_STOP_SERVICE) {
            stopSelf()
        } else if (intent?.action == Constants.ACTION_RESTART_SERVICE) {
            stopSelf()
            startService(Intent(this, AppDetectionService::class.java))
        } else {
            handleAppDetection()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        scope.cancel()
        kizzyRPC.closeRPC()
        super.onDestroy()
    }

    private fun handleAppDetection() {
        val enabledPackages = getEnabledPackages()

        val stopIntent = createStopIntent()
        pendingIntent = createPendingIntent(stopIntent)

        val restartIntent = createRestartIntent()
        restartPendingIntent = PendingIntent.getService(
            this,
            0, restartIntent, PendingIntent.FLAG_IMMUTABLE
        )
        // Adding action to notification builder here to avoid having multiple Exit buttons
        // https://github.com/dead8309/Kizzy/issues/197
        notificationBuilder
            .setSmallIcon(R.drawable.ic_apps)
            .addAction(R.drawable.ic_apps, getString(R.string.restart), restartPendingIntent)
            .addAction(R.drawable.ic_apps, getString(R.string.exit), pendingIntent)


        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            startForeground(Constants.NOTIFICATION_ID, createDefaultNotification())
        } else {
            startForeground(Constants.NOTIFICATION_ID, createDefaultNotification(), FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }

        val rpcButtons = getRpcButtons()

        // Load the games list on its own, so app detection doesn't wait for a download.
        scope.launch { gameMatcher = loadGameMatcher() }
        scope.launch {
            while (isActive) {
                val queryUsageStats = getUsageStats()

                if (queryUsageStats != null && queryUsageStats.size > 1) {
                    val packageName = getLatestPackageName(queryUsageStats)
                    if (packageName != null && packageName !in EXCLUDED_APPS) {
                        // Read every pass, so the Games RPC switch applies without a restart.
                        val autoDetectGames = Prefs[Prefs.APPS_RPC_AUTO_DETECT_GAMES, false]
                        handleValidPackage(packageName, enabledPackages, rpcButtons, autoDetectGames)
                    }
                }
                delay(5000)
            }
        }
    }

    /** Uses the cached list when there is one, so detection works offline; downloads it otherwise. */
    private suspend fun loadGameMatcher(): DetectableGameMatcher? {
        val games = detectableGamesRepository.getCachedDetectableGames().ifEmpty {
            runCatching { detectableGamesRepository.getDetectableGames() }.getOrDefault(emptyList())
        }
        return games.takeIf { it.isNotEmpty() }?.let { DetectableGameMatcher(it) }
    }

    /**
     * Finds the Discord game for [packageName], the way Discord links mobile games:
     * by Google Play package first, then by app name. An app the user didn't turn on
     * is only matched by name when Android marks it as a game, so apps that happen
     * to share a name with a desktop program (Calculator, Firefox) aren't shown.
     */
    private fun findGame(packageName: String, userEnabled: Boolean, autoDetect: Boolean): DetectableGame? {
        val matcher = gameMatcher ?: return null
        matcher.matchPackage(packageName)?.let { return it.takeIf { userEnabled || autoDetect } }
        if (!userEnabled && !(autoDetect && isGameApp(packageName))) return null
        val appName = AppUtils.getAppName(packageName)?.takeIf { it.isNotBlank() } ?: return null
        return matcher.matchName(appName)
    }

    private fun isGameApp(packageName: String): Boolean = runCatching {
        val info = packageManager.getApplicationInfo(packageName, 0)
        @Suppress("DEPRECATION")
        info.category == ApplicationInfo.CATEGORY_GAME || info.flags and ApplicationInfo.FLAG_IS_GAME != 0
    }.getOrDefault(false)

    private fun getEnabledPackages(): List<String> {
        val apps = Prefs[Prefs.ENABLED_APPS, "[]"]
        return Json.decodeFromString(apps)
    }

    private fun getRpcButtons(): RpcButtons {
        val rpcButtonsString = Prefs[Prefs.RPC_BUTTONS_DATA, "{}"]
        return Json.decodeFromString(rpcButtonsString)
    }

    private fun getUsageStats(): List<UsageStats>? {
        val usageStatsManager = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        val currentTimeMillis = System.currentTimeMillis()
        return usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            currentTimeMillis - 10000,
            currentTimeMillis
        )
    }

    private fun getLatestPackageName(usageStats: List<UsageStats>): String? {
        val treeMap: SortedMap<Long, UsageStats> = TreeMap()
        for (usageStatsItem in usageStats) {
            treeMap[usageStatsItem.lastTimeUsed] = usageStatsItem
        }
        return treeMap.lastKey()?.let { treeMap[it]?.packageName }
    }

    private suspend fun handleValidPackage(
        packageName: String,
        enabledPackages: List<String>,
        rpcButtons: RpcButtons,
        autoDetectGames: Boolean,
    ) {
        if (packageName == runningPackage && autoDetectGames == runningAutoDetect) return
        runningAutoDetect = autoDetectGames
        val userEnabled = packageName in enabledPackages
        val game = findGame(packageName, userEnabled, autoDetectGames)
        if (userEnabled || game != null) {
            // Same app, only the switch changed, and the result is the same: keep the presence.
            if (packageName != runningPackage || !kizzyRPC.isRpcRunning()) {
                handleEnabledPackage(packageName, rpcButtons, game)
            }
            runningPackage = packageName
        } else {
            handleDisabledPackage()
            runningPackage = ""
        }
    }

    private suspend fun handleEnabledPackage(
        packageName: String,
        rpcButtons: RpcButtons,
        game: DetectableGame?,
    ) {
        // Switching straight from one app to another: replace the old presence.
        if (kizzyRPC.isRpcRunning()) kizzyRPC.closeRPC()
        val gameImage = game?.imageUrl
        kizzyRPC.apply {
            clearButtons()
            // A matched game is sent as the real Discord application, so the
            // profile shows that game just like desktop detection does.
            setApplicationId(game?.id)
            setName(game?.name ?: AppUtils.getAppName(packageName))
            setStartTimestamps(System.currentTimeMillis())
            setStatus(Prefs[Prefs.CUSTOM_ACTIVITY_STATUS, "dnd"])
            setLargeImage(
                if (gameImage != null) RpcImage.ExternalImage(gameImage)
                else RpcImage.ApplicationIcon(packageName, this@AppDetectionService)
            )
            if (Prefs[Prefs.USE_RPC_BUTTONS, false]) {
                with(rpcButtons) {
                    setButton1(button1.takeIf { it.isNotEmpty() })
                    setButton1URL(button1Url.takeIf { it.isNotEmpty() })
                    setButton2(button2.takeIf { it.isNotEmpty() })
                    setButton2URL(button2Url.takeIf { it.isNotEmpty() })
                }
            }
            build()
        }
        notificationManager.notify(
            Constants.NOTIFICATION_ID, notificationBuilder
                .setContentText(game?.name ?: packageName)
                .setLargeIcon(
                    rpcImage = RpcImage.ApplicationIcon(packageName, this@AppDetectionService),
                    context = this@AppDetectionService
                )
                .build()
        )
    }

    private fun handleDisabledPackage() {
        if (kizzyRPC.isRpcRunning()) {
            kizzyRPC.closeRPC()
        }
        notificationManager.notify(Constants.NOTIFICATION_ID, createDefaultNotification())
    }

    private fun createDefaultNotification(): Notification {
        return Notification.Builder(this, Constants.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_apps)
            .setContentTitle(getString(R.string.service_enabled))
            .addAction(R.drawable.ic_apps, getString(R.string.exit), pendingIntent)
            .addAction(R.drawable.ic_apps, getString(R.string.restart), restartPendingIntent)
            .build()
    }

    private fun createStopIntent(): Intent {
        val stopIntent = Intent(this, AppDetectionService::class.java)
        stopIntent.action = Constants.ACTION_STOP_SERVICE
        return stopIntent
    }

    private fun createRestartIntent(): Intent {
        val restartIntent = Intent(this, AppDetectionService::class.java)
        restartIntent.action = Constants.ACTION_RESTART_SERVICE
        return restartIntent
    }

    private fun createPendingIntent(stopIntent: Intent): PendingIntent {
        return PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        val EXCLUDED_APPS = listOf("com.my.kizzy", "com.discord")
    }
}
