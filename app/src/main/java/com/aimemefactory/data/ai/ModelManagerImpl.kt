package com.aimemefactory.data.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.aimemefactory.domain.ai.LocalLlmEngine
import com.aimemefactory.domain.ai.ModelLifecycleState
import com.aimemefactory.domain.ai.ModelManager
import com.aimemefactory.domain.ai.ModelManagerStatus
import com.aimemefactory.domain.ai.ModelQuantization
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Coordinates GGUF quantization selection, resumable WorkManager downloads,
 * SHA-256 verification status, RAM checks, and loading/unloading into [LocalLlmEngine].
 */
class ModelManagerImpl(
    context: Context,
    private val resourceMonitor: DeviceResourceMonitor,
    private val llmEngine: LocalLlmEngine,
) : ModelManager {

    private val workManager = WorkManager.getInstance(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(ModelManagerStatus())
    override val status: StateFlow<ModelManagerStatus> = _status.asStateFlow()

    init {
        refreshStatus()
        observeWorkProgress()
    }

    override fun refreshStatus() {
        val resources = resourceMonitor.snapshot()
        val downloaded = scanDownloadedQuantizations()
        val selected = _status.value.selectedQuantization
        val currentState = _status.value.lifecycleState

        val derivedState = when {
            currentState == ModelLifecycleState.DOWNLOADING ||
                currentState == ModelLifecycleState.VERIFYING ||
                currentState == ModelLifecycleState.LOADING -> currentState
            llmEngine.isModelLoaded -> ModelLifecycleState.LOADED
            selected in downloaded -> ModelLifecycleState.READY_UNLOADED
            else -> ModelLifecycleState.NOT_DOWNLOADED
        }

        _status.update {
            it.copy(
                downloadedQuantizations = downloaded,
                lifecycleState = derivedState,
                isCompiledWithLlama = llmEngine.isCompiledWithLlama,
                deviceResources = resources,
            )
        }
    }

    override fun selectQuantization(quantization: ModelQuantization) {
        _status.update { it.copy(selectedQuantization = quantization, errorMessage = null) }
        refreshStatus()
    }

    override fun startDownload(quantization: ModelQuantization) {
        _status.update {
            it.copy(
                selectedQuantization = quantization,
                lifecycleState = ModelLifecycleState.DOWNLOADING,
                downloadProgressPercent = 0,
                errorMessage = null,
            )
        }

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.KEY_QUANT_ID to quantization.id))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .build()

        workManager.enqueueUniqueWork(
            ModelDownloadWorker.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun cancelDownload() {
        workManager.cancelUniqueWork(ModelDownloadWorker.WORK_NAME)
        _status.update {
            it.copy(
                lifecycleState = if (it.selectedQuantization in scanDownloadedQuantizations()) {
                    ModelLifecycleState.READY_UNLOADED
                } else {
                    ModelLifecycleState.NOT_DOWNLOADED
                },
                downloadProgressPercent = 0,
            )
        }
        refreshStatus()
    }

    override suspend fun loadSelectedModel(): Result<Unit> {
        val quant = _status.value.selectedQuantization
        val path = getDownloadedModelPath(quant)
            ?: return Result.failure(IllegalStateException("${quant.displayName} is not downloaded yet."))

        val resources = resourceMonitor.snapshot()
        if (resources.isLowMemorySystem || resources.availableRamMb < 650L) {
            val msg = "Critical low memory (${resources.availableRamMb} MB free). Close background apps or use Offline Smart Fallback."
            _status.update { it.copy(deviceResources = resources, errorMessage = msg) }
            return Result.failure(IllegalStateException(msg))
        }

        _status.update { it.copy(lifecycleState = ModelLifecycleState.LOADING, errorMessage = null) }
        val result = llmEngine.loadModel(path)
        result.onSuccess {
            _status.update {
                it.copy(
                    lifecycleState = ModelLifecycleState.LOADED,
                    deviceResources = resourceMonitor.snapshot(),
                    errorMessage = null,
                )
            }
        }.onFailure { err ->
            _status.update {
                it.copy(
                    lifecycleState = ModelLifecycleState.ERROR,
                    errorMessage = err.message ?: "Failed to load model",
                )
            }
        }
        return result
    }

    override suspend fun unloadModel() {
        llmEngine.unloadModel()
        _status.update { it.copy(lifecycleState = ModelLifecycleState.READY_UNLOADED) }
        refreshStatus()
    }

    override suspend fun deleteModel(quantization: ModelQuantization) {
        if (llmEngine.isModelLoaded && _status.value.selectedQuantization == quantization) {
            llmEngine.unloadModel()
        }
        val dir = resourceMonitor.modelsDir
        File(dir, quantization.fileName).delete()
        File(dir, "${quantization.fileName}.part").delete()
        _status.update { it.copy(errorMessage = null) }
        refreshStatus()
    }

    override fun getDownloadedModelPath(quantization: ModelQuantization): String? {
        val file = File(resourceMonitor.modelsDir, quantization.fileName)
        return if (file.exists() && file.length() > 0L) file.absolutePath else null
    }

    private fun scanDownloadedQuantizations(): Set<ModelQuantization> {
        val dir = resourceMonitor.modelsDir
        return ModelQuantization.entries.filter { q ->
            val file = File(dir, q.fileName)
            file.exists() && file.length() == q.expectedSizeBytes
        }.toSet()
    }

    private fun observeWorkProgress() {
        scope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.WORK_NAME)
                .collectLatest { infos ->
                    val info = infos.firstOrNull() ?: return@collectLatest
                    when (info.state) {
                        WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED -> {
                            val progress = info.progress.getInt(ModelDownloadWorker.KEY_PROGRESS, 0)
                            val workerState = info.progress.getString(ModelDownloadWorker.KEY_STATE)
                            val dlBytes = info.progress.getLong(ModelDownloadWorker.KEY_DOWNLOADED_BYTES, 0L)
                            val totalBytes = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, 0L)
                            val lifecycle = if (workerState == ModelDownloadWorker.STATE_VERIFYING) {
                                ModelLifecycleState.VERIFYING
                            } else {
                                ModelLifecycleState.DOWNLOADING
                            }
                            _status.update {
                                it.copy(
                                    lifecycleState = lifecycle,
                                    downloadProgressPercent = progress,
                                    downloadedBytes = dlBytes,
                                    totalBytes = totalBytes,
                                )
                            }
                        }

                        WorkInfo.State.SUCCEEDED -> {
                            _status.update {
                                it.copy(
                                    lifecycleState = ModelLifecycleState.READY_UNLOADED,
                                    downloadProgressPercent = 100,
                                    errorMessage = null,
                                )
                            }
                            refreshStatus()
                        }

                        WorkInfo.State.FAILED -> {
                            val err = info.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Download failed"
                            _status.update {
                                it.copy(
                                    lifecycleState = ModelLifecycleState.ERROR,
                                    errorMessage = err,
                                )
                            }
                            refreshStatus()
                        }

                        WorkInfo.State.CANCELLED -> {
                            _status.update { it.copy(lifecycleState = ModelLifecycleState.NOT_DOWNLOADED) }
                            refreshStatus()
                        }

                        WorkInfo.State.BLOCKED -> Unit
                    }
                }
        }
    }
}
