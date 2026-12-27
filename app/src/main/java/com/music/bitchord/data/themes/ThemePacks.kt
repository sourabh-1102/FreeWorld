package com.music.bitchord.data.themes

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.music.bitchord.data.Http
import com.music.bitchord.ui.theme.SilverfyPalette
import com.music.bitchord.ui.theme.ThemeSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Themes as downloadable packs instead of code and resources in the APK.
 *
 * Only Classic ships with the app. Every other theme lives in the repo's
 * `theme-packs/` folder: an `index.json` listing them (name, group, swatches,
 * size) and, per theme, a `pack.json` with its colours plus any files it draws
 * with (the Vampire theme's bat sprites, for one). The picker lists the index;
 * picking a theme that isn't on the phone downloads its pack once into the
 * app's files, then applies it. A newer pack version in the index is fetched
 * the next time the catalog refreshes, so themes update without an app update,
 * and new themes appear the moment they are added to the folder.
 */
object ThemePacks {

    /** Where the packs are published: the repo's theme-packs/ folder, on main unless the build says otherwise. */
    val BASE_URL = "https://raw.githubusercontent.com/${com.music.bitchord.BuildConfig.GITHUB_REPO}/${com.music.bitchord.BuildConfig.THEME_PACKS_REF}/theme-packs/"

    private const val DIR = "theme-packs"
    private const val INDEX_FILE = "index.json"
    private const val PACK_FILE = "pack.json"
    private const val SEEN_FILE = "seen.txt"
    private val SAFE_NAME = Regex("[a-z0-9][a-z0-9_.-]{0,63}")

    @Serializable
    data class Entry(
        val id: String,
        val name: String,
        val section: String,
        val dark: Boolean,
        /** Page, accent and second accent, as the picker shows them. */
        val swatch: List<String>,
        /** The pack's whole download, for the picker's size note. */
        val bytes: Long = 0,
        val version: Int = 1,
    )

    @Serializable
    data class Index(val schema: Int = 1, val themes: List<Entry> = emptyList())

    @Serializable
    data class Asset(val name: String, val sha256: String? = null, val bytes: Long = 0)

    @Serializable
    data class Pack(
        val schema: Int = 1,
        val id: String,
        val version: Int = 1,
        val name: String,
        val section: String,
        val dark: Boolean,
        val colors: Map<String, String>,
        val assets: List<Asset> = emptyList(),
    )

    /** Where one theme's download stands, for the picker's row. */
    sealed interface Status {
        data class Downloading(val fraction: Float) : Status
        data class Failed(val message: String) : Status
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private lateinit var root: File

    private val _catalog = MutableStateFlow<List<Entry>>(emptyList())
    /** Every theme the repo offers, from the last index fetched (kept on disk for offline use). */
    val catalog: StateFlow<List<Entry>> = _catalog.asStateFlow()

    private val _installed = MutableStateFlow<Map<String, InstalledPack>>(emptyMap())
    /** Themes on the phone, ready to apply. */
    val installed: StateFlow<Map<String, InstalledPack>> = _installed.asStateFlow()

    private val _status = MutableStateFlow<Map<String, Status>>(emptyMap())
    val status: StateFlow<Map<String, Status>> = _status.asStateFlow()

    data class InstalledPack(val pack: Pack, val palette: SilverfyPalette, val dir: File, val bytes: Long)

    /** Reads what is already on disk. Cheap: a few small JSON files, so it runs before the first frame. */
    fun init(context: Context) {
        root = File(context.filesDir, DIR).apply { mkdirs() }
        File(root, INDEX_FILE).takeIf { it.exists() }?.let { file ->
            runCatching { parseIndex(file.readText()) }.getOrNull()?.let { _catalog.value = it.themes }
        }
        val found = root.listFiles { f -> f.isDirectory && !f.name.endsWith(".tmp") }.orEmpty()
            .mapNotNull { dir -> loadInstalled(dir) }
            .associateBy { it.pack.id }
        _installed.value = found
    }

    fun palette(id: String): SilverfyPalette? = _installed.value[id]?.palette

    /** A file the theme ships with (a sprite, a texture), or null when the pack isn't installed. */
    fun assetFile(id: String, name: String): File? =
        _installed.value[id]?.dir?.let { File(it, name) }?.takeIf { it.isFile }

    /**
     * Fetches the index, keeps it for offline use, and brings installed packs
     * up to a newer version when the index has one. False when offline.
     */
    suspend fun refreshCatalog(): Boolean = withContext(Dispatchers.IO) {
        val text = fetchText(BASE_URL + INDEX_FILE) ?: return@withContext false
        val index = runCatching { parseIndex(text) }.getOrNull() ?: return@withContext false
        runCatching { File(root, INDEX_FILE).writeText(text) }
        _catalog.value = index.themes
        index.themes
            .filter { entry -> (_installed.value[entry.id]?.pack?.version ?: Int.MAX_VALUE) < entry.version }
            .forEach { install(it.id) }
        true
    }

    /**
     * On every launch: refreshes the list, updates downloaded themes, and
     * downloads whatever is new since this phone last looked, so a new theme is
     * there to pick without anyone fetching it. Putting it on is ThemeUpdates'
     * business. False when the list could not be reached. The first time, with nothing to compare against, only the newest one
     * (the index's last) is fetched rather than the whole list.
     */
    suspend fun syncOnLaunch(): Boolean = withContext(Dispatchers.IO) {
        if (!refreshCatalog()) return@withContext false
        val seenFile = File(root, SEEN_FILE)
        val seen = runCatching { seenFile.readLines().toSet() }.getOrNull()
        val ids = _catalog.value.map { it.id }
        val fresh = newThemes(ids, seen).filter { it !in _installed.value }
        // One that fails (the signal dropped) stays unseen, and is tried again next launch.
        val failed = fresh.filterNot { install(it) }.toSet()
        runCatching { seenFile.writeText((ids - failed).joinToString("\n")) }
        true
    }

    /** The themes in [ids] to fetch, given the ones already [seen]; null when this phone has never looked. */
    internal fun newThemes(ids: List<String>, seen: Set<String>?): List<String> =
        if (seen == null) ids.takeLast(1) else ids.filter { it !in seen }

    /** Downloads (or re-downloads) one theme's pack and registers it. True when it is ready to apply. */
    suspend fun install(id: String): Boolean = withContext(Dispatchers.IO) {
        if (!SAFE_NAME.matches(id)) return@withContext false
        lock.withLock {
            setStatus(id, Status.Downloading(0f))
            val result = runCatching {
                val packText = fetchText("$BASE_URL$id/$PACK_FILE") ?: error("Offline")
                val pack = parsePack(packText)
                check(pack.id == id) { "Pack mismatch" }
                toPalette(pack) // Fails here, not later, on a pack with bad colours.
                val tmp = File(root, "$id.tmp").apply { deleteRecursively(); mkdirs() }
                File(tmp, PACK_FILE).writeText(packText)
                val total = pack.assets.sumOf { it.bytes }.coerceAtLeast(1)
                var done = 0L
                pack.assets.forEach { asset ->
                    check(SAFE_NAME.matches(asset.name)) { "Bad asset name" }
                    val file = File(tmp, asset.name)
                    download("$BASE_URL$id/${asset.name}", file) { read ->
                        setStatus(id, Status.Downloading(((done + read).toFloat() / total).coerceIn(0f, 1f)))
                    }
                    asset.sha256?.let { expected ->
                        check(sha256(file).equals(expected, ignoreCase = true)) { "Checksum mismatch: ${asset.name}" }
                    }
                    done += file.length()
                }
                val dir = File(root, id)
                dir.deleteRecursively()
                check(tmp.renameTo(dir)) { "Couldn't save the theme" }
                loadInstalled(dir) ?: error("Couldn't read the theme")
            }
            result.onSuccess { installedPack ->
                _installed.update { it + (id to installedPack) }
                clearStatus(id)
            }.onFailure { error ->
                File(root, "$id.tmp").deleteRecursively()
                setStatus(id, Status.Failed(error.message ?: "Download failed"))
            }
            result.isSuccess
        }
    }

    /** Frees a downloaded theme's space. The theme in use is never removed. */
    fun remove(id: String, inUse: String) {
        if (id == inUse || !SAFE_NAME.matches(id)) return
        File(root, id).deleteRecursively()
        _installed.update { it - id }
    }

    // ── Parsing, kept free of Android so the tests can reach it ───────────────

    internal fun parseIndex(text: String): Index = json.decodeFromString(Index.serializer(), text)

    internal fun parsePack(text: String): Pack = json.decodeFromString(Pack.serializer(), text)

    internal fun parseColor(hex: String): Color {
        val digits = hex.removePrefix("#")
        require(digits.length == 6 || digits.length == 8) { "Bad colour $hex" }
        val value = digits.toLong(16)
        return if (digits.length == 6) Color(0xFF000000 or value) else Color(value)
    }

    internal fun toPalette(pack: Pack): SilverfyPalette {
        fun c(key: String) = parseColor(pack.colors[key] ?: error("Missing colour $key"))
        return SilverfyPalette(
            id = pack.id,
            name = pack.name,
            section = runCatching { ThemeSection.valueOf(pack.section) }.getOrDefault(ThemeSection.MYSTICAL_FANTASY),
            dark = pack.dark,
            bg = c("bg"), surface = c("surface"), surface2 = c("surface2"),
            text = c("text"), text2 = c("text2"),
            accent = c("accent"), onAccent = c("onAccent"), accent2 = c("accent2"),
            divider = c("divider"),
        )
    }

    // ── Plumbing ──────────────────────────────────────────────────────────────

    private fun loadInstalled(dir: File): InstalledPack? = runCatching {
        val pack = parsePack(File(dir, PACK_FILE).readText())
        InstalledPack(pack, toPalette(pack), dir, dir.walkTopDown().filter { it.isFile }.sumOf { it.length() })
    }.getOrNull()

    private fun fetchText(url: String): String? = runCatching {
        Http.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) response.body?.string() else null
        }
    }.getOrNull()

    private fun download(url: String, target: File, onProgress: (Long) -> Unit) {
        Http.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val body = response.body ?: error("Empty download")
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        total += read
                        onProgress(total)
                    }
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun setStatus(id: String, status: Status) = _status.update { it + (id to status) }

    private fun clearStatus(id: String) = _status.update { it - id }
}
