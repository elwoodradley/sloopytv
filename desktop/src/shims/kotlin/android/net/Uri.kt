package android.net

class Uri private constructor(private val s: String) {
    val scheme: String? get() = s.substringBefore(':', "").ifBlank { null }
    val path: String? get() = runCatching { java.net.URI(s).path }.getOrNull()
    override fun toString() = s
    companion object {
        fun parse(s: String) = Uri(s)
        fun fromFile(f: java.io.File) = Uri(f.toURI().toString())
    }
}
