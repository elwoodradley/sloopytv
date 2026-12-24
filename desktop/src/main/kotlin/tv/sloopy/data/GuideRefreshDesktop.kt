package tv.sloopy.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import tv.sloopy.TLog
import tv.sloopy.data.db.SloopyDb

// Desktop refreshes channels and listings in separate calls. Finish the second call too,
// so observers reload the committed generation even when the channel list didn't change.
internal suspend fun desktopGuideRefresh(
    provider: ProviderRecord,
    db: SloopyDb,
    state: MutableStateFlow<RefreshState>,
    load: suspend () -> Int,
): Int {
    try {
        if (provider.kind == ProviderKind.M3U && provider.epgUrl.isNullOrBlank()) {
            state.value = RefreshState.Failed("Add a guide URL in provider settings to load listings.")
            return 0
        }
        val count = load()
        if (count > 0) state.value = RefreshState.Done(db.channels().count(provider.id), count)
        return count
    } catch (cancelled: CancellationException) {
        state.value = RefreshState.Idle
        throw cancelled
    } catch (error: Exception) {
        state.value = RefreshState.Failed(TLog.userMessage(error))
        throw error
    }
}
