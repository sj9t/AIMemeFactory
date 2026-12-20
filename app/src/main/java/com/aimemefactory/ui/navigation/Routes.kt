package com.aimemefactory.ui.navigation

import kotlinx.serialization.Serializable

sealed interface AppRoute {
    @Serializable
    data object Projects : AppRoute

    @Serializable
    data object Templates : AppRoute

    @Serializable
    data object VideoStudio : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data class Editor(val projectId: String) : AppRoute

    @Serializable
    data class Export(val projectId: String) : AppRoute

    @Serializable
    data object ModelManager : AppRoute

    @Serializable
    data object ImageGenerator : AppRoute
}
