package app.maya.platform.store

import app.maya.contracts.KeyValueStore
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * File-backed [KeyValueStore] for app-private storage (base design §6.4, PN9 Stores).
 * Keys are hex-encoded so they cannot escape [dir]; each value is one UTF-8 file written atomically.
 * Device-backed ports (SecretStore, ContactsPort, PackagesPort) and the "WhatsApp raw-contact flag"
 * and "launchable list" acceptance items need device probes and are not implemented here.
 */
class AtomicKeyValueStore(private val dir: File) : KeyValueStore {
    private val lock = Any()

    override fun get(k: String): String? = synchronized(lock) {
        val f = fileFor(k)
        if (!f.isFile) return null
        val text = f.readText(StandardCharsets.UTF_8)
        if (text.isEmpty()) null else text
    }

    override fun put(k: String, v: String?) {
        synchronized(lock) {
            val f = fileFor(k)
            if (v == null) {
                f.delete()
            } else {
                AtomicFiles.writeTextAtomically(f, v)
            }
        }
    }

    private fun fileFor(k: String): File {
        require(k.isNotEmpty()) { "key must not be empty" }
        require(!k.contains('/') && !k.contains('\\') && !k.contains("..")) { "key must be a plain name" }
        val name = MessageDigest.getInstance("SHA-256")
            .digest(k.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        if (!dir.exists() && !dir.mkdirs()) error("cannot create store directory")
        return File(dir, name)
    }
}
