package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.PreferencesStore
import com.example.data.update.CheckResult
import com.example.data.update.UpdateChecker
import com.example.data.update.UpdateInfo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface UpdateUiState {
  data object Idle : UpdateUiState

  data object Checking : UpdateUiState

  data class UpToDate(val checkedAtMs: Long) : UpdateUiState

  data class NoReleases(val checkedAtMs: Long) : UpdateUiState

  data class Available(val info: UpdateInfo) : UpdateUiState

  data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateUiState

  data class ReadyToInstall(val info: UpdateInfo, val file: File) : UpdateUiState

  data class Error(val message: String) : UpdateUiState
}

/** Looks for newer GitHub releases (on a schedule and on demand) and drives download + install. */
class UpdateViewModel(
    private val app: Application,
    private val preferencesStore: PreferencesStore,
    private val checker: UpdateChecker = UpdateChecker(BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS.toList()),
) : ViewModel() {

  private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
  val state: StateFlow<UpdateUiState> = _state.asStateFlow()

  /** The update dialog is open; "Later" closes it without losing the state. */
  private val _dialogOpen = MutableStateFlow(false)
  val dialogOpen: StateFlow<Boolean> = _dialogOpen.asStateFlow()

  private val busy: Boolean
    get() = _state.value is UpdateUiState.Checking || _state.value is UpdateUiState.Downloading

  /** Settings button: always checks, and always shows the answer. */
  fun checkNow() = check(manual = true)

  /** Called whenever the app comes to the foreground: checks only if enabled and the interval has passed. */
  fun maybeCheckOnLaunch() {
    if (busy) return
    viewModelScope.launch {
      val prefs = preferencesStore.preferencesFlow.first()
      val dueAt = prefs.lastUpdateCheckMs + prefs.updateIntervalHours * HOUR_MS
      if (prefs.updateCheckEnabled && System.currentTimeMillis() >= dueAt) check(manual = false)
    }
  }

  private fun check(manual: Boolean) {
    if (busy) return
    _state.value = UpdateUiState.Checking
    viewModelScope.launch {
      try {
        val result = checker.check()
        val now = System.currentTimeMillis()
        preferencesStore.setLastUpdateCheck(now)
        _state.value =
            when (result) {
              is CheckResult.UpToDate -> UpdateUiState.UpToDate(now)
              CheckResult.NoReleases -> UpdateUiState.NoReleases(now)
              is CheckResult.Available -> {
                val skipped = preferencesStore.preferencesFlow.first().skippedVersion
                if (!manual && skipped == result.info.version) {
                  UpdateUiState.UpToDate(now)
                } else {
                  _dialogOpen.value = true
                  UpdateUiState.Available(result.info)
                }
              }
            }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _state.value = UpdateUiState.Error(e.message ?: "Couldn't reach GitHub")
      }
    }
  }

  fun download() {
    val info = (_state.value as? UpdateUiState.Available)?.info ?: return
    if (info.apkUrl == null) return
    _state.value = UpdateUiState.Downloading(info, 0f)
    viewModelScope.launch {
      try {
        val file =
            checker.download(info, File(app.cacheDir, "updates")) { p ->
              _state.value = UpdateUiState.Downloading(info, p)
            }
        _state.value = UpdateUiState.ReadyToInstall(info, file)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _state.value = UpdateUiState.Error(e.message ?: "Download failed")
      }
    }
  }

  /** Hands the downloaded APK to Android's installer, first asking for "install unknown apps" if needed. */
  fun install(context: Context) {
    val ready = _state.value as? UpdateUiState.ReadyToInstall ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
      context.startActivity(
          Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
      return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", ready.file)
    context.startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  }

  fun openDialog() {
    _dialogOpen.value = true
  }

  fun later() {
    _dialogOpen.value = false
  }

  fun skipVersion() {
    val version =
        when (val s = _state.value) {
          is UpdateUiState.Available -> s.info.version
          is UpdateUiState.ReadyToInstall -> s.info.version
          else -> null
        }
    _dialogOpen.value = false
    if (version != null) viewModelScope.launch { preferencesStore.setSkippedVersion(version) }
  }

  fun setEnabled(on: Boolean) {
    viewModelScope.launch { preferencesStore.setUpdateCheckEnabled(on) }
  }

  fun setIntervalHours(hours: Int) {
    viewModelScope.launch { preferencesStore.setUpdateIntervalHours(hours) }
  }

  companion object {
    private const val HOUR_MS = 60L * 60L * 1000L

    fun factory(app: Application, preferencesStore: PreferencesStore): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
          @Suppress("UNCHECKED_CAST")
          override fun <T : ViewModel> create(modelClass: Class<T>): T =
              UpdateViewModel(app, preferencesStore) as T
        }
  }
}
