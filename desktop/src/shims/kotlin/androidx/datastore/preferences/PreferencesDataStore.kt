package androidx.datastore.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlin.properties.ReadOnlyProperty

/** Android's `preferencesDataStore` delegate: one store per name, in the app's data folder. */
fun preferencesDataStore(name: String): ReadOnlyProperty<android.content.Context, DataStore<Preferences>> {
    var instance: DataStore<Preferences>? = null
    return ReadOnlyProperty { ctx, _ ->
        synchronized(name) {
            instance ?: PreferenceDataStoreFactory.create(produceFile = { java.io.File(ctx.filesDir, "datastore/$name.preferences_pb") }).also { instance = it }
        }
    }
}
