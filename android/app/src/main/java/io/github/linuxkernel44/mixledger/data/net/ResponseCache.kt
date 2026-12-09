package io.github.linuxkernel44.mixledger.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * The last good answer of each GET, kept in the app's private cache folder so screens still open with no connection.
 * One instance per server/link (its own folder). It is wiped on sign-out, when changing server, and when a link ends.
 */
class ResponseCache(private val dir: File) {
    private fun file(path: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        return File(dir, "$name.json")
    }

    suspend fun save(path: String, body: String) = withContext(Dispatchers.IO) {
        runCatching {
            dir.mkdirs()
            val target = file(path)
            val tmp = File(dir, target.name + ".part")
            tmp.writeText(body)
            tmp.renameTo(target)
        }
        Unit
    }

    suspend fun load(path: String): String? = withContext(Dispatchers.IO) {
        runCatching { file(path).takeIf { it.exists() }?.readText() }.getOrNull()
    }

    fun clear() { dir.deleteRecursively() }

    companion object {
        /**
         * Everything readable is worth keeping except what is useless or sensitive offline: media addresses (they expire
         * within hours), the sign-in endpoints, one-off connect URLs and the live Dropbox browser.
         */
        fun isCacheable(path: String): Boolean {
            val p = path.trimStart('/')
            return !p.startsWith("api/auth") && !p.startsWith("api/health") && !p.startsWith("api/dropbox") &&
                !p.contains("/stream") && !p.contains("/download") && !p.contains("/export")
        }
    }
}
