package com.aimemefactory.ui.settings

import android.net.Uri
import app.cash.turbine.test
import com.aimemefactory.domain.model.BackupConflictResolution
import com.aimemefactory.domain.model.BackupRestoreSummary
import com.aimemefactory.domain.model.ExportFormat
import com.aimemefactory.domain.model.ThemeMode
import com.aimemefactory.domain.model.UserPreferences
import com.aimemefactory.domain.repository.BackupRepository
import com.aimemefactory.domain.repository.SettingsRepository
import com.aimemefactory.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeSettingsRepo : SettingsRepository {
        val state = MutableStateFlow(UserPreferences())
        override val preferences: Flow<UserPreferences> = state
        override suspend fun setThemeMode(mode: ThemeMode) {
            state.value = state.value.copy(themeMode = mode)
        }
        override suspend fun setUseDynamicColor(enabled: Boolean) {
            state.value = state.value.copy(useDynamicColor = enabled)
        }
        override suspend fun setDefaultExportFormat(format: ExportFormat) {
            state.value = state.value.copy(defaultExportFormat = format)
        }
    }

    private class FakeBackupRepo : BackupRepository {
        override suspend fun exportBackupZip(destinationUri: Uri) = 0
        override suspend fun restoreBackupZip(sourceUri: Uri, conflictResolution: BackupConflictResolution) =
            BackupRestoreSummary(0, 0, 0)
    }

    @Test
    fun `theme and export format updates reflect in preferences`() = runTest {
        val repo = FakeSettingsRepo()
        repo.preferences.test {
            assertEquals(ThemeMode.SYSTEM, awaitItem().themeMode)

            repo.setThemeMode(ThemeMode.DARK)
            assertEquals(ThemeMode.DARK, awaitItem().themeMode)

            repo.setDefaultExportFormat(ExportFormat.WEBP)
            assertEquals(ExportFormat.WEBP, awaitItem().defaultExportFormat)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
