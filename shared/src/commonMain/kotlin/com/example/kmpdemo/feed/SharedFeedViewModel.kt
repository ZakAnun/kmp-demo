package com.example.kmpdemo.feed

import com.example.kmpdemo.platform.BleScanner
import com.example.kmpdemo.platform.BluetoothSummary
import com.example.kmpdemo.platform.ble.BleLinkReport
import com.example.kmpdemo.platform.ble.LeControllerProbe
import com.example.kmpdemo.platform.ble.runBleLinkPractice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SharedFeedUiState(
    val events: List<GitHubEventRow> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val bluetooth: BluetoothSummary? = null,
    val bleLink: BleLinkReport? = null,
    val bleError: String? = null,
    val isBleRefreshing: Boolean = false,
    /** 每次「重读蓝牙」成功后递增，便于 iOS 等结果不变时仍有可见反馈。 */
    val bleReadGeneration: Int = 0,
)

class SharedFeedViewModel(
    private val repository: GitHubEventsRepository =
        createGitHubEventsRepository(createAppHttpClient()),
    private val bleScanner: BleScanner = BleScanner(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var bleJob: Job? = null

    private val _uiState = MutableStateFlow(SharedFeedUiState())
    val uiState: StateFlow<SharedFeedUiState> = _uiState.asStateFlow()

    fun loadFeed() {
        scope.launch {
            _uiState.update {
                it.copy(isLoading = true, errorMessage = null)
            }
            runCatching { repository.fetchPublicFeed(30) }
                .onSuccess { rows ->
                    _uiState.update {
                        it.copy(events = rows, isLoading = false, errorMessage = null)
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = e.message ?: e.toString())
                    }
                }
        }
    }

    fun refreshBleSummary(userInitiated: Boolean = true) {
        bleJob?.cancel()
        bleJob = scope.launch {
            _uiState.update { it.copy(isBleRefreshing = true, bleError = null) }
            val summaryResult = catching { bleScanner.readSummary() }
            val probe = if (userInitiated) {
                catching { bleScanner.probeLeController() }
                    .getOrElse { LeControllerProbe.failed(it.message) }
            } else {
                LeControllerProbe.notScanned()
            }
            val report = catching { runBleLinkPractice(probe) }
            _uiState.update { state ->
                val link = report.getOrNull() ?: state.bleLink
                val failure = summaryResult.exceptionOrNull() ?: report.exceptionOrNull()
                state.copy(
                    bluetooth = summaryResult.getOrNull() ?: state.bluetooth,
                    bleLink = link,
                    bleError = failure?.message ?: failure?.toString(),
                    isBleRefreshing = false,
                    bleReadGeneration = if (userInitiated && summaryResult.isSuccess) {
                        state.bleReadGeneration + 1
                    } else {
                        state.bleReadGeneration
                    },
                )
            }
        }
    }

    fun onCleared() {
        scope.cancel()
    }
}

private suspend fun <T> catching(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }
