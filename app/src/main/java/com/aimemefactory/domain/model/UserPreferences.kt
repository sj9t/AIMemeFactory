package com.aimemefactory.domain.model

enum class ThemeMode(val label: String) {
    SYSTEM("System Default"),
    LIGHT("Light"),
    DARK("Dark"),
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    val defaultExportFormat: ExportFormat = ExportFormat.PNG,
)

enum class BackupConflictResolution {
    KEEP_BOTH,
    OVERWRITE,
    SKIP,
}

data class BackupRestoreSummary(
    val importedProjects: Int,
    val skippedProjects: Int,
    val importedTemplates: Int,
)
