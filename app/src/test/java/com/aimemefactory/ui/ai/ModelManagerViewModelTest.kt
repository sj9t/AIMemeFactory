package com.aimemefactory.ui.ai

import app.cash.turbine.test
import com.aimemefactory.domain.ai.DeviceMemoryStatus
import com.aimemefactory.domain.ai.ModelLifecycleState
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.ModelManagerStatus
import com.aimemefactory.domain.ai.ModelQuantization
import com.aimemefactory.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModelManagerViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeModelManager : ModelManager {
        private val _status = MutableStateFlow(
            ModelManagerStatus(
                selectedQuantization = ModelQuantization.Q4_K_M,
                downloadedQuantizations = setOf(ModelQuantization.Q4_K_M),
                lifecycleState = ModelLifecycleState.READY_UNLOADED,
                isCompiledWithLlama = true,
                deviceResources = DeviceMemoryStatus(3200L, 8192L, false, 12000L),
            ),
        )
        override val status: StateFlow<ModelManagerStatus> = _status

        override fun refreshStatus() {}
        override fun selectQuantization(quantization: ModelQuantization) {
            _status.value = _status.value.copy(selectedQuantization = quantization)
        }
        override fun startDownload(quantization: ModelQuantization) {
            _status.value = _status.value.copy(lifecycleState = ModelLifecycleState.DOWNLOADING)
        }
        override fun cancelDownload() {
            _status.value = _status.value.copy(lifecycleState = ModelLifecycleState.NOT_DOWNLOADED)
        }
        override suspend fun loadSelectedModel(): Result<Unit> {
            _status.value = _status.value.copy(lifecycleState = ModelLifecycleState.LOADED)
            return Result.success(Unit)
        }
        override suspend fun unloadModel() {
            _status.value = _status.value.copy(lifecycleState = ModelLifecycleState.READY_UNLOADED)
        }
        override suspend fun deleteModel(quantization: ModelQuantization) {
            _status.value = _status.value.copy(downloadedQuantizations = emptySet())
        }
        override fun getDownloadedModelPath(quantization: ModelQuantization): String? = "/data/model.gguf"
    }

    @Test
    fun `quantization selection load and unload update UI state`() = runTest {
        val vm = ModelManagerViewModel(FakeModelManager())

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(ModelQuantization.Q4_K_M, initial.status.selectedQuantization)

            vm.selectQuantization(ModelQuantization.Q3_K_M)
            assertEquals(ModelQuantization.Q3_K_M, awaitItem().status.selectedQuantization)

            vm.loadSelectedModel()
            assertEquals(ModelLifecycleState.LOADED, awaitItem().status.lifecycleState)

            vm.unloadModel()
            assertEquals(ModelLifecycleState.READY_UNLOADED, awaitItem().status.lifecycleState)

            cancelAndIgnoreRemainingEvents()
        }
    }
}
