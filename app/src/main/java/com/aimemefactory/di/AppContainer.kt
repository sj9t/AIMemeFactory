package com.aimemefactory.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import com.aimemefactory.data.ai.DeviceResourceMonitor
import com.aimemefactory.data.ai.GeminiVisionClient
import com.aimemefactory.data.ai.JniLlamaEngine
import com.aimemefactory.data.ai.MemeCaptionGenerator
import com.aimemefactory.data.ai.MlKitVisionAnalyzer
import com.aimemefactory.data.ai.ModelManagerImpl
import com.aimemefactory.data.ai.StableDiffusionClient
import com.aimemefactory.data.backup.ZipBackupManager
import com.aimemefactory.data.export.MediaExporter
import com.aimemefactory.data.local.datastore.GeminiPreferencesStore
import com.aimemefactory.data.local.datastore.ImageGenPreferencesStore
import com.aimemefactory.data.local.datastore.UserPreferencesDataStore
import com.aimemefactory.data.local.db.AppDatabase
import com.aimemefactory.data.local.storage.AssetCatalog
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.data.media.GifExportEngine
import com.aimemefactory.data.media.Media3VideoProcessor
import com.aimemefactory.data.rendering.FontRegistry
import com.aimemefactory.data.rendering.MemeBitmapRenderer
import com.aimemefactory.data.repository.ProjectRepositoryImpl
import com.aimemefactory.data.repository.TemplateRepositoryImpl
import com.aimemefactory.domain.ai.LocalLlmEngine
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.VisionAnalyzer
import com.aimemefactory.domain.repository.BackupRepository
import com.aimemefactory.domain.repository.ProjectRepository
import com.aimemefactory.domain.repository.SettingsRepository
import com.aimemefactory.domain.repository.TemplateRepository
import kotlinx.serialization.json.Json

/**
 * Lightweight manual dependency container keeping Phase 1 builds fast and test-friendly.
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val database: AppDatabase = Room.databaseBuilder(
        appContext,
        AppDatabase::class.java,
        "ai_meme_factory.db",
    ).build()

    val mediaStorage = PrivateMediaStorage(appContext)
    val assetCatalog = AssetCatalog(appContext, json)
    val fontRegistry = FontRegistry(appContext)
    val bitmapRenderer = MemeBitmapRenderer(
        context = appContext,
        mediaStorage = mediaStorage,
        assetCatalog = assetCatalog,
        fontRegistry = fontRegistry,
    )
    val mediaExporter = MediaExporter(appContext)

    val settingsRepository: SettingsRepository = UserPreferencesDataStore(appContext)

    val templateRepository: TemplateRepository = TemplateRepositoryImpl(
        templateDao = database.templateDao(),
        assetCatalog = assetCatalog,
        mediaStorage = mediaStorage,
    )

    val projectRepository: ProjectRepository = ProjectRepositoryImpl(
        projectDao = database.projectDao(),
        editHistoryDao = database.editHistoryDao(),
        mediaStorage = mediaStorage,
        bitmapRenderer = bitmapRenderer,
        json = json,
    )

    val backupRepository: BackupRepository = ZipBackupManager(
        context = appContext,
        projectDao = database.projectDao(),
        historyDao = database.editHistoryDao(),
        templateDao = database.templateDao(),
        mediaStorage = mediaStorage,
        json = json,
    )

    val resourceMonitor = DeviceResourceMonitor(appContext)
    val visionAnalyzer: VisionAnalyzer = MlKitVisionAnalyzer(appContext, mediaStorage)
    val localLlmEngine: LocalLlmEngine = JniLlamaEngine()
    val modelManager: ModelManager = ModelManagerImpl(
        context = appContext,
        resourceMonitor = resourceMonitor,
        llmEngine = localLlmEngine,
    )
    val memeCaptionGenerator = MemeCaptionGenerator(
        visionAnalyzer = visionAnalyzer,
        llmEngine = localLlmEngine,
        modelManager = modelManager,
    )

    val geminiPreferencesStore = GeminiPreferencesStore(appContext)
    val geminiVisionClient = GeminiVisionClient(
        context = appContext,
        mediaStorage = mediaStorage,
        geminiStore = geminiPreferencesStore,
    )
    val videoProcessor = Media3VideoProcessor(appContext, fontRegistry)
    val gifExportEngine = GifExportEngine(appContext, fontRegistry)

    val imageGenPreferencesStore = ImageGenPreferencesStore(appContext)
    val stableDiffusionClient = StableDiffusionClient(
        context = appContext,
        prefsStore = imageGenPreferencesStore,
        projectRepository = projectRepository,
    )
}

inline fun <reified VM : ViewModel> viewModelFactory(
    crossinline creator: () -> VM,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = creator() as T
}
