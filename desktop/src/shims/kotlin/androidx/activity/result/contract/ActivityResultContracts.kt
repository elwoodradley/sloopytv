package androidx.activity.result.contract

abstract class ActivityResultContract<I, O> {
    abstract fun run(input: I, done: (O) -> Unit)
}

class ActivityResult(val resultCode: Int, val data: android.content.Intent?)

object ActivityResultContracts {
    class StartActivityForResult : ActivityResultContract<android.content.Intent, ActivityResult>() {
        override fun run(input: android.content.Intent, done: (ActivityResult) -> Unit) =
            throw UnsupportedOperationException("Not available on the desktop")
    }

    /** Picks a folder with the desktop's chooser; the answer is a file:// Uri. */
    class OpenDocumentTree : ActivityResultContract<android.net.Uri?, android.net.Uri?>() {
        override fun run(input: android.net.Uri?, done: (android.net.Uri?) -> Unit) {
            tv.sloopy.desktop.FolderPicker.pick { dir -> done(dir?.let { android.net.Uri.fromFile(it) }) }
        }
    }
}
