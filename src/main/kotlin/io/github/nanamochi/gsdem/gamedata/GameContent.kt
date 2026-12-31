package io.github.nanamochi.gsdem.gamedata

import io.github.nanamochi.gsdem.AssetException
import io.github.nanamochi.gsdem.gamedata.formats.Spr
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.Path

private val FALLBACK_DIR = Regex("""^\s*fallback_dir\s+"?([^"\s]+)"?\s*$""")
private const val ENGINE_FALLBACK = "valve"

/** Content folders searched in addition to a game's base folder. */
data class ContentOptions(
    val language: String? = null,
    val hd: Boolean = false,
    val addon: Boolean = false,
)

/** One game folder searched for files. */
data class ContentSource(val label: String, val directory: Path)

/** The game folders searched in order for a file. */
class GameContent private constructor(val sources: List<ContentSource>) {
    private val spriteFrameCache = HashMap<String, Int?>()

    /** Finds [name] in the first folder that has it, or returns null. */
    fun find(name: String): Path? {
        val parts = name.components()
        for (source in sources) {
            val path = source.directory.findIn(parts)
            if (path != null) return path
        }

        return null
    }

    /** Reads the contents of [path]. */
    fun read(path: Path): ByteArray =
        try {
            Files.readAllBytes(path)
        } catch (cause: IOException) {
            throw AssetException("cannot read $path: ${cause.message}", cause)
        }

    /** Finds and reads [name]. */
    fun read(name: String): ByteArray {
        val path =
            find(name)
                ?: throw AssetException(
                    "${name.replace('\\', '/')} is in none of ${sources.joinToString { it.label }}",
                )

        return read(path)
    }

    /** Frame count of the sprite at [path], or null when it cannot be read. */
    fun spriteFrames(path: String): Int? {
        val key = path.replace('\\', '/').lowercase()
        synchronized(spriteFrameCache) {
            if (spriteFrameCache.containsKey(key)) return spriteFrameCache[key]

            return runCatching { Spr(read(key)).frames.size }
                .getOrNull()
                .also { spriteFrameCache[key] = it }
        }
    }

    /** Searches [install] for [game] and any folders selected by [options]. */
    constructor(
        install: Path,
        game: String,
        options: ContentOptions = ContentOptions(),
    ) : this(install.sourcesIn(game, options) { name -> name })

    /** Searches each install in order for [game] and any folders selected by [options]. */
    constructor(
        installs: List<Path>,
        game: String,
        options: ContentOptions = ContentOptions(),
    ) : this(
        installs.flatMapIndexed { index, install ->
            install.sourcesIn(game, options) { name ->
                if (index == 0) name else install.resolve(name).toString()
            }
        },
    )
}

private fun Path.sourcesIn(
    game: String,
    options: ContentOptions,
    label: (String) -> String,
): List<ContentSource> {
    val gameNames = gameFolders(game)
    val language = options.language?.oneComponent("language folder")
    val games = buildList {
        for (base in gameNames) {
            add(base)
            entryName(base)?.let { baseFolder ->
                resolve(baseFolder).fallbackDir()?.let { fallback ->
                    val valid = fallback.oneComponent("fallback_dir")
                    if (none { it.equals(valid, ignoreCase = true) }) add(valid)
                }
            }
        }
        if (none { it.equals(ENGINE_FALLBACK, ignoreCase = true) }) add(ENGINE_FALLBACK)
    }

    val sources = ArrayList<ContentSource>()
    for (gameFolder in games) {
        val folders = buildList {
            if (options.addon) add("${gameFolder}_addon")
            if (language != null) add("${gameFolder}_$language")
            if (options.hd) add("${gameFolder}_hd")
            add(gameFolder)
            add("${gameFolder}_downloads")
        }

        for (folder in folders) {
            val entry = entryName(folder) ?: continue
            val directory = resolve(entry)
            if (Files.isDirectory(directory)) {
                sources.add(ContentSource(label(entry), directory))
            }
        }
    }

    return sources
}

private fun gameFolders(game: String): List<String> {
    val base = game.oneComponent("game folder")
    // Older AG demos record "aghl"; AG installs use the "ag" folder.
    return if (base.equals("aghl", ignoreCase = true)) listOf(base, "ag") else listOf(base)
}

private fun Path.findIn(parts: List<String>): Path? {
    var current = this
    for (part in parts) {
        val match = current.entryName(part) ?: return null
        current = current.resolve(match)
    }

    return current.takeIf { Files.isRegularFile(it) }
}

private fun Path.entryName(name: String): String? {
    val entries = listDirectory() ?: return null
    if (name in entries) return name

    val matches = entries.filter { it.equals(name, ignoreCase = true) }
    return when (matches.size) {
        0 -> null
        1 -> matches[0]
        else ->
            throw AssetException(
                "$name matches more than one entry ignoring case: " + matches.joinToString(),
            )
    }
}

private fun Path.listDirectory(): List<String>? =
    try {
        Files.list(this).use { stream ->
            stream.map { it.fileName.toString() }.toList()
        }
    } catch (_: NoSuchFileException) {
        null
    } catch (_: NotDirectoryException) {
        null
    } catch (cause: IOException) {
        throw AssetException("cannot list $this: ${cause.message}", cause)
    }

private fun Path.fallbackDir(): String? {
    val fileName = entryName("liblist.gam") ?: return null
    val file = resolve(fileName)
    val text =
        try {
            Files.readAllBytes(file).decodeToString()
        } catch (cause: IOException) {
            throw AssetException("cannot read $file: ${cause.message}", cause)
        }

    for (line in text.lineSequence()) {
        val code = line.substringBefore("//").trim()
        val match = FALLBACK_DIR.matchEntire(code) ?: continue

        return match.groupValues[1]
    }

    return null
}

private fun String.components(): List<String> {
    val normalized = replace('\\', '/')
    if (normalized.isEmpty()) throw AssetException("empty asset name")
    if (normalized.startsWith("/") || normalized.contains(':')) {
        throw AssetException("asset name $this is outside the game folders")
    }
    if (normalized.contains('\u0000')) {
        throw AssetException("asset name contains a NUL character")
    }

    val parts = normalized.split('/')
    if (parts.any { it.isEmpty() || it == "." || it == ".." }) {
        throw AssetException("asset name $this escapes the game folders")
    }

    return parts
}

private fun String.oneComponent(label: String): String {
    val parts = components()
    if (parts.size != 1) throw AssetException("$label $this has more than one component")

    return parts[0]
}
