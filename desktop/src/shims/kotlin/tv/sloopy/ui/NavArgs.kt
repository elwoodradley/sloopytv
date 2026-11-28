package tv.sloopy.ui

import androidx.savedstate.read

// Android's Bundle getters on the navigation library's SavedState, for SloopyRoot's routes.
internal fun androidx.savedstate.SavedState.getString(key: String): String? = read { getStringOrNull(key) }
internal fun androidx.savedstate.SavedState.getLong(key: String): Long = read { getLongOrNull(key) ?: 0L }
