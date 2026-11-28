package tv.sloopy.update

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

data class UpdateInfo(val version: String, val url: String, val notes: String?, val sizeBytes: Long)

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    data class Available(val info: UpdateInfo) : UpdateState()
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateState()
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState()
    data class Failed(val message: String) : UpdateState()
    data class NeedsPermission(val info: UpdateInfo) : UpdateState()
}

/**
 * The Android updater installs APKs from the GitHub release. The desktop build comes from a
 * package (or a fresh download) instead, so this one never looks anything up and never offers an
 * update: the Android release channel is left alone.
 */
class Updater(@Suppress("UNUSED_PARAMETER") context: Context) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    val launches = kotlinx.coroutines.flow.MutableSharedFlow<android.content.Intent>(extraBufferCapacity = 2)

    suspend fun check(force: Boolean = false): UpdateState { _state.value = UpdateState.UpToDate; return UpdateState.UpToDate }
    fun relaunch(): Boolean = false
    suspend fun install(info: UpdateInfo) {}
}
