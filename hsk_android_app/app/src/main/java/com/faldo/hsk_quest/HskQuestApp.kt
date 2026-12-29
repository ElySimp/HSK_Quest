package com.faldo.hsk_quest

import android.app.Application
import android.content.Context
import com.faldo.hsk_quest.data.local.AppDatabase
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.HskJsonLoader
import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.remote.ApiService
import com.faldo.hsk_quest.data.remote.RetrofitClient
import com.faldo.hsk_quest.data.repository.AuthRepository
import com.faldo.hsk_quest.data.repository.BattleRepository
import com.faldo.hsk_quest.data.repository.BattleSyncManager
import com.faldo.hsk_quest.data.repository.LeaderboardRepository
import com.faldo.hsk_quest.data.repository.PlayerRepository
import com.faldo.hsk_quest.engine.CustomTfliteHandwritingRecognizer
import com.faldo.hsk_quest.engine.HandwritingEngineRegistry
import com.faldo.hsk_quest.ui.theme.AmbientMoodStore
import com.faldo.hsk_quest.util.SoundPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entry point. Owns the manual dependency container.
 */
class HskQuestApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        com.faldo.hsk_quest.util.TtsHelper.configure(this, container.engineSettingsManager)
        container.warmUpAsync()
    }
}

/**
 * Lightweight manual DI: lazily creates singletons shared across the app.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val tokenManager: TokenManager by lazy { TokenManager(appContext) }
    val networkMonitor: com.faldo.hsk_quest.util.NetworkMonitor by lazy {
        com.faldo.hsk_quest.util.NetworkMonitor(appContext)
    }
    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val vocabMasteryDao by lazy { database.vocabMasteryDao() }
    val pendingBattleSyncDao by lazy { database.pendingBattleSyncDao() }
    val appNotificationDao by lazy { database.appNotificationDao() }
    val cachedPetDao by lazy { database.cachedPetDao() }
    val cachedDailyQuestDao by lazy { database.cachedDailyQuestDao() }
    val pendingSyncActionDao by lazy { database.pendingSyncActionDao() }
    val apiService: ApiService by lazy { RetrofitClient.create(tokenManager, engineSettingsManager) }
    val hskJsonLoader: HskJsonLoader by lazy { HskJsonLoader(appContext) }
    val soundPlayer: SoundPlayer by lazy {
        SoundPlayer(
            context = appContext,
            isSfxEnabled = { engineSettingsManager.sfxEnabled.value },
            sfxVolumeProvider = { engineSettingsManager.sfxVolume.value },
        )
    }
    val tfliteRecognizer: CustomTfliteHandwritingRecognizer? by lazy {
        CustomTfliteHandwritingRecognizer.createOrNull(appContext)
    }
    val mandarinToneEvaluator: com.faldo.hsk_quest.engine.TfliteMandarinToneEvaluator? by lazy {
        com.faldo.hsk_quest.engine.TfliteMandarinToneEvaluator.createOrNull(appContext)
    }
    val questionDeckManager: com.faldo.hsk_quest.engine.QuestionDeckManager by lazy {
        com.faldo.hsk_quest.engine.QuestionDeckManager(appContext)
    }
    val catQuestionScheduler: com.faldo.hsk_quest.engine.TfliteCatQuestionScheduler? by lazy {
        com.faldo.hsk_quest.engine.TfliteCatQuestionScheduler.createOrNull(appContext)
    }
    val engineSettingsManager: EngineSettingsManager by lazy {
        EngineSettingsManager(appContext)
    }
    val appUpdateManager: com.faldo.hsk_quest.util.AppUpdateManager by lazy {
        com.faldo.hsk_quest.util.AppUpdateManager(appContext)
    }
    val ambientMoodStore: AmbientMoodStore by lazy {
        AmbientMoodStore()
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(
            api = apiService,
            tokenManager = tokenManager,
            playerDao = database.playerDao(),
            onAccountCleared = ::clearAllUserCaches,
        )
    }
    val playerRepository: PlayerRepository by lazy {
        PlayerRepository(
            api = apiService,
            tokenManager = tokenManager,
            playerDao = database.playerDao(),
            stageProgressDao = database.stageProgressDao(),
            pendingBattleSyncDao = pendingBattleSyncDao,
            appNotificationDao = appNotificationDao,
            cachedPetDao = cachedPetDao,
            cachedDailyQuestDao = cachedDailyQuestDao,
            pendingSyncActionDao = pendingSyncActionDao,
            engineSettingsManager = engineSettingsManager,
        )
    }
    val battleRepository: BattleRepository by lazy {
        BattleRepository(
            api = apiService,
            tokenManager = tokenManager,
            playerDao = database.playerDao(),
            onLocalPlayerUpdated = { playerRepository.onExternalLocalPlayerUpdated(it) },
        )
    }
    val petRepository: com.faldo.hsk_quest.data.repository.PetRepository by lazy {
        com.faldo.hsk_quest.data.repository.PetRepository(
            api = apiService,
            cachedPetDao = cachedPetDao,
            pendingSyncActionDao = pendingSyncActionDao,
            tokenManager = tokenManager,
            networkMonitor = networkMonitor,
        )
    }
    val questRepository: com.faldo.hsk_quest.data.repository.QuestRepository by lazy {
        com.faldo.hsk_quest.data.repository.QuestRepository(
            api = apiService,
            playerRepository = playerRepository,
            cachedDailyQuestDao = cachedDailyQuestDao,
            pendingSyncActionDao = pendingSyncActionDao,
            pendingBattleSyncDao = pendingBattleSyncDao,
            tokenManager = tokenManager,
            networkMonitor = networkMonitor,
        )
    }
    val translatorRepository: com.faldo.hsk_quest.data.repository.TranslatorRepository by lazy {
        com.faldo.hsk_quest.data.repository.TranslatorRepository(apiService)
    }
    val gachaRepository: com.faldo.hsk_quest.data.repository.GachaRepository by lazy {
        com.faldo.hsk_quest.data.repository.GachaRepository(apiService)
    }
    val shopRepository: com.faldo.hsk_quest.data.repository.ShopRepository by lazy {
        com.faldo.hsk_quest.data.repository.ShopRepository(apiService, appContext)
    }
    val stageRepository: com.faldo.hsk_quest.data.repository.StageRepository by lazy {
        com.faldo.hsk_quest.data.repository.StageRepository(
            database.stageProgressDao(),
            tokenManager,
            database.playerDao()
        )
    }
    val leaderboardRepository: LeaderboardRepository by lazy {
        LeaderboardRepository(apiService)
    }
    val battleSyncManager: BattleSyncManager by lazy {
        BattleSyncManager(
            pendingBattleSyncDao = pendingBattleSyncDao,
            appNotificationDao = appNotificationDao,
            battleRepository = battleRepository,
            playerRepository = playerRepository,
            petRepository = petRepository,
            tokenManager = tokenManager,
            networkMonitor = networkMonitor,
            pendingSyncActionDao = pendingSyncActionDao,
            questRepository = questRepository,
            backgroundScope = appScope,
        )
    }

    /**
     * Clears in-memory and scoped caches across user-bound repositories on logout or account switch.
     */
    fun clearAllUserCaches() {
        playerRepository.clearMemoryCache()
        petRepository.clearMemoryCache()
        shopRepository.clearMemoryCache()
        questRepository.clearMemoryCache()
    }

    /**
     * Initializes TFLite interpreters, HSK-1 assets, and background queue synchronization
     * off the main thread so cold app startup stays instantaneous.
     */
    fun warmUpAsync() {
        // Hydrate auth token immediately so restored screens do not race behind TFLite initialization.
        appScope.launch(Dispatchers.IO) {
            runCatching { tokenManager.load() }
        }
        appScope.launch {
            runCatching {
                tfliteRecognizer?.let { tflite ->
                    HandwritingEngineRegistry.activeRecognizer = tflite
                }
            }
            runCatching { mandarinToneEvaluator }
            runCatching { catQuestionScheduler }
            runCatching { hskJsonLoader.loadLevel(1) }
            runCatching { hskJsonLoader.loadClozeMap(1) }
            runCatching {
                battleSyncManager.startAutoSync(appScope)
                if (networkMonitor.isOnline() && !tokenManager.load().isNullOrBlank()) {
                    battleSyncManager.flushPendingQueue()
                }
            }
        }
    }
}
