package com.aimemefactory.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.aimemefactory.di.AppContainer
import com.aimemefactory.di.viewModelFactory
import com.aimemefactory.domain.ai.ImageGenPreferences
import com.aimemefactory.ui.ai.ImageGenScreen
import com.aimemefactory.ui.ai.ImageGenViewModel
import com.aimemefactory.ui.ai.ModelManagerScreen
import com.aimemefactory.ui.ai.ModelManagerViewModel
import com.aimemefactory.ui.editor.EditorScreen
import com.aimemefactory.ui.editor.EditorViewModel
import com.aimemefactory.ui.export.ExportScreen
import com.aimemefactory.ui.export.ExportViewModel
import com.aimemefactory.ui.projects.ProjectsScreen
import com.aimemefactory.ui.projects.ProjectsViewModel
import com.aimemefactory.ui.settings.SettingsScreen
import com.aimemefactory.ui.settings.SettingsViewModel
import com.aimemefactory.ui.templates.TemplatesScreen
import com.aimemefactory.ui.templates.TemplatesViewModel
import com.aimemefactory.ui.video.VideoStudioScreen
import com.aimemefactory.ui.video.VideoStudioViewModel

@Composable
fun AiMemeFactoryRoot(
    container: AppContainer,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val imageGenPrefs by container.imageGenPreferencesStore.preferences
        .collectAsStateWithLifecycle(initialValue = ImageGenPreferences())

    val showBottomBar = currentDest?.hasRoute<AppRoute.Projects>() == true ||
        currentDest?.hasRoute<AppRoute.Templates>() == true ||
        currentDest?.hasRoute<AppRoute.VideoStudio>() == true ||
        currentDest?.hasRoute<AppRoute.Settings>() == true

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentDest?.hasRoute<AppRoute.Projects>() == true,
                        onClick = {
                            navController.navigate(AppRoute.Projects) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Default.Folder, contentDescription = null) },
                        label = { Text("Projects") },
                    )
                    NavigationBarItem(
                        selected = currentDest?.hasRoute<AppRoute.Templates>() == true,
                        onClick = {
                            navController.navigate(AppRoute.Templates) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Default.Collections, contentDescription = null) },
                        label = { Text("Templates") },
                    )
                    NavigationBarItem(
                        selected = currentDest?.hasRoute<AppRoute.VideoStudio>() == true,
                        onClick = {
                            navController.navigate(AppRoute.VideoStudio) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Default.Movie, contentDescription = null) },
                        label = { Text("Video/GIF") },
                    )
                    NavigationBarItem(
                        selected = currentDest?.hasRoute<AppRoute.Settings>() == true,
                        onClick = {
                            navController.navigate(AppRoute.Settings) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Settings") },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppRoute.Projects,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable<AppRoute.Projects> {
                val vm: ProjectsViewModel = viewModel(
                    factory = viewModelFactory {
                        ProjectsViewModel(
                            projectRepository = container.projectRepository,
                            backupRepository = container.backupRepository,
                        )
                    },
                )
                ProjectsScreen(
                    viewModel = vm,
                    mediaStorage = container.mediaStorage,
                    onOpenEditor = { pid -> navController.navigate(AppRoute.Editor(pid)) },
                    onBrowseTemplates = {
                        navController.navigate(AppRoute.Templates) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    isSdFeatureEnabled = imageGenPrefs.isFeatureEnabled,
                    onOpenImageGenerator = { navController.navigate(AppRoute.ImageGenerator) },
                )
            }

            composable<AppRoute.Templates> {
                val vm: TemplatesViewModel = viewModel(
                    factory = viewModelFactory {
                        TemplatesViewModel(
                            templateRepository = container.templateRepository,
                            projectRepository = container.projectRepository,
                        )
                    },
                )
                TemplatesScreen(
                    viewModel = vm,
                    mediaStorage = container.mediaStorage,
                    onProjectCreated = { pid -> navController.navigate(AppRoute.Editor(pid)) },
                )
            }

            composable<AppRoute.VideoStudio> {
                val vm: VideoStudioViewModel = viewModel(
                    factory = viewModelFactory {
                        VideoStudioViewModel(
                            appContext = container.appContext,
                            videoProcessor = container.videoProcessor,
                            gifExporter = container.gifExportEngine,
                            captionGenerator = container.memeCaptionGenerator,
                            modelManager = container.modelManager,
                            geminiVisionClient = container.geminiVisionClient,
                            geminiStore = container.geminiPreferencesStore,
                        )
                    },
                )
                VideoStudioScreen(
                    viewModel = vm,
                    fontRegistry = container.fontRegistry,
                )
            }

            composable<AppRoute.Settings> {
                val vm: SettingsViewModel = viewModel(
                    factory = viewModelFactory {
                        SettingsViewModel(
                            settingsRepository = container.settingsRepository,
                            backupRepository = container.backupRepository,
                            mediaStorage = container.mediaStorage,
                            geminiStore = container.geminiPreferencesStore,
                            imageGenStore = container.imageGenPreferencesStore,
                        )
                    },
                )
                SettingsScreen(
                    viewModel = vm,
                    onOpenModelManager = { navController.navigate(AppRoute.ModelManager) },
                    onOpenImageGenerator = { navController.navigate(AppRoute.ImageGenerator) },
                )
            }

            composable<AppRoute.ImageGenerator> {
                val vm: ImageGenViewModel = viewModel(
                    factory = viewModelFactory {
                        ImageGenViewModel(
                            prefsStore = container.imageGenPreferencesStore,
                            client = container.stableDiffusionClient,
                        )
                    },
                )
                ImageGenScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() },
                    onProjectCreated = { pid ->
                        navController.navigate(AppRoute.Editor(pid)) {
                            popUpTo(AppRoute.ImageGenerator) { inclusive = true }
                        }
                    },
                )
            }

            composable<AppRoute.ModelManager> {
                val vm: ModelManagerViewModel = viewModel(
                    factory = viewModelFactory {
                        ModelManagerViewModel(modelManager = container.modelManager)
                    },
                )
                ModelManagerScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable<AppRoute.Editor> { entry ->
                val route = entry.toRoute<AppRoute.Editor>()
                val vm: EditorViewModel = viewModel(
                    factory = viewModelFactory {
                        EditorViewModel(
                            projectId = route.projectId,
                            projectRepository = container.projectRepository,
                            captionGenerator = container.memeCaptionGenerator,
                            modelManager = container.modelManager,
                            geminiVisionClient = container.geminiVisionClient,
                            geminiStore = container.geminiPreferencesStore,
                        )
                    },
                )
                EditorScreen(
                    viewModel = vm,
                    mediaStorage = container.mediaStorage,
                    assetCatalog = container.assetCatalog,
                    fontRegistry = container.fontRegistry,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateExport = { pid -> navController.navigate(AppRoute.Export(pid)) },
                    onOpenModelManager = { navController.navigate(AppRoute.ModelManager) },
                )
            }

            composable<AppRoute.Export> { entry ->
                val route = entry.toRoute<AppRoute.Export>()
                val vm: ExportViewModel = viewModel(
                    factory = viewModelFactory {
                        ExportViewModel(
                            projectId = route.projectId,
                            projectRepository = container.projectRepository,
                            settingsRepository = container.settingsRepository,
                            bitmapRenderer = container.bitmapRenderer,
                            mediaExporter = container.mediaExporter,
                        )
                    },
                )
                ExportScreen(
                    viewModel = vm,
                    onNavigateBack = { navController.popBackStack() },
                )
            }
        }
    }
}
