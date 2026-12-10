package com.music.bitchord.playback.smart

import android.content.Context
import com.music.bitchord.BuildConfig
import com.music.bitchord.data.Http
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Automix's ONNX weights, downloaded the first time they are needed rather than
 * shipped inside the APK (13.5 MB of it, about 5.5 MB of the download).
 *
 * They live in the repo's `models/` folder, read from the same place and ref as
 * the theme packs. Each file is checked against the checksum this build
 * expects before it is used, so a broken or changed download is thrown away
 * and fetched again next time rather than fed to the model.
 *
 * [path] blocks while it downloads, so call it only off the main thread (the
 * trackers only ask from inside an analysis pass). If it can't download, it
 * throws: the trackers already treat a missing model as "no grid" and try
 * again on the next track.
 */
object OnDemandModels {

    private val BASE_URL =
        "https://raw.githubusercontent.com/${BuildConfig.GITHUB_REPO}/${BuildConfig.THEME_PACKS_REF}/models/"

    /** File name to its SHA-256, as committed under models/. */
    private val CHECKSUMS = mapOf(
        BeatTracker.MODEL_ASSET to "9dc29f1fcd713d18f48a2755109fce01429ba6d1639607af8ae5c7449b47070f",
        VocalTracker.MODEL_ASSET to "a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb",
    )

    private val lock = Any()

    /** The model's file on disk, downloading and checking it first if it isn't there yet. */
    fun path(context: Context, name: String): String {
        val expected = requireNotNull(CHECKSUMS[name]) { "Unknown model $name" }
        val dir = File(context.filesDir, "models").apply { mkdirs() }
        val file = File(dir, name)
        synchronized(lock) {
            if (file.isFile && file.length() > 0L) return file.absolutePath
            // Earlier builds unpacked the same weights from assets into filesDir: reuse them.
            val legacy = File(context.filesDir, name)
            if (legacy.isFile && sha256(legacy) == expected) {
                if (legacy.renameTo(file)) return file.absolutePath
            }
            val partial = File(dir, "$name.part")
            try {
                Http.client.newCall(Request.Builder().url(BASE_URL + name).build()).execute().use { response ->
                    check(response.isSuccessful) { "HTTP ${response.code} for $name" }
                    val body = response.body ?: error("Empty download for $name")
                    body.byteStream().use { input -> partial.outputStream().use { input.copyTo(it, 64 * 1024) } }
                }
                check(sha256(partial) == expected) { "Checksum mismatch for $name" }
                check(partial.renameTo(file)) { "Could not save $name" }
            } finally {
                partial.delete()
            }
            return file.absolutePath
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
