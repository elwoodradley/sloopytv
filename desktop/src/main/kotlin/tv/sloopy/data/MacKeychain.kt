package tv.sloopy.data

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/** Keep the vault key out of process arguments and the data folder on macOS. */
internal object MacKeychain {
    private interface Security : Library {
        fun SecKeychainFindGenericPassword(keychain: Pointer?, serviceLength: Int, service: String,
            accountLength: Int, account: String, length: IntByReference, data: PointerByReference, item: Pointer?): Int
        fun SecKeychainItemFreeContent(attributes: Pointer?, data: Pointer): Int
        fun SecKeychainAddGenericPassword(keychain: Pointer?, serviceLength: Int, service: String,
            accountLength: Int, account: String, length: Int, data: ByteArray, item: Pointer?): Int
    }

    private val api by lazy { Native.load("/System/Library/Frameworks/Security.framework/Security", Security::class.java) }
    private const val service = "tv.sloopy.desktop"
    private const val account = "vault.v1"

    fun loadOrCreate(candidate: ByteArray?): ByteArray? {
        val length = IntByReference()
        val data = PointerByReference()
        val result = api.SecKeychainFindGenericPassword(null, service.length, service,
            account.length, account, length, data, null)
        if (result == -25300 && candidate != null) { // errSecItemNotFound
            val status = api.SecKeychainAddGenericPassword(null, service.length, service,
                account.length, account, candidate.size, candidate, null)
            return candidate.takeIf { status == 0 }
        }
        if (result != 0) return null
        val pointer = data.value ?: return null
        return try {
            if (length.value == 32) pointer.getByteArray(0, 32) else null
        } finally {
            api.SecKeychainItemFreeContent(null, pointer)
        }
    }
}
