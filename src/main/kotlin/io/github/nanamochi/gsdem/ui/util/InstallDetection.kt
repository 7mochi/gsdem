package io.github.nanamochi.gsdem.ui.util

import java.nio.file.Files
import java.nio.file.Path

/** Finds a Half-Life install in Steam libraries. */
object InstallDetection {
    fun find(
        env: Map<String, String> = System.getenv(),
        os: String = System.getProperty("os.name"),
        home: Path? = System.getProperty("user.home")?.let(Path::of),
    ): Path? {
        for (steamDirectory in env.steamDirectories(os, home)) {
            for (library in steamDirectory.steamLibraries()) {
                library.findInstallInLibrary()?.let {
                    return it
                }
            }
        }

        return null
    }

    fun looksInstalled(directory: Path): Boolean {
        val valve = directory.resolve("valve")
        if (!Files.isDirectory(valve)) return false

        val valveFiles = listOf("liblist.gam", "halflife.wad", "cached.wad", "gfx.wad", "valve.rc")
        return valveFiles.any { Files.isRegularFile(valve.resolve(it)) }
    }

    private fun Map<String, String>.steamDirectories(
        os: String,
        home: Path?,
    ): List<Path> {
        val directories = LinkedHashSet<Path>()
        when {
            os.isWindows() -> {
                envVar("ProgramFiles(x86)")?.let { directories.add(Path.of(it, "Steam")) }
                envVar("ProgramFiles")?.let { directories.add(Path.of(it, "Steam")) }
                envVar("SystemDrive")?.let { directories.add(Path.of(it, "Steam")) }
                envVar("LOCALAPPDATA")?.let { directories.add(Path.of(it, "Steam")) }
            }
            os.isMac() -> {
                home?.let {
                    directories.add(
                        it.resolve("Library").resolve("Application Support").resolve("Steam"),
                    )
                }
            }
            else -> {
                home?.let {
                    directories.add(it.resolve(".local").resolve("share").resolve("Steam"))
                    directories.add(it.resolve(".steam").resolve("steam"))
                    directories.add(it.resolve(".steam").resolve("root"))
                    directories.add(it.resolve(".steam").resolve("debian-installation"))
                    directories.add(
                        it.resolve(".var")
                            .resolve("app")
                            .resolve("com.valvesoftware.Steam")
                            .resolve(".local")
                            .resolve("share")
                            .resolve("Steam"),
                    )
                    directories.add(
                        it.resolve("snap")
                            .resolve("steam")
                            .resolve("common")
                            .resolve(".local")
                            .resolve("share")
                            .resolve("Steam"),
                    )
                }
            }
        }

        return directories.toList()
    }

    private fun Path.steamLibraries(): List<Path> {
        val out = LinkedHashSet<Path>()
        out.add(this)
        for (relative in listOf("steamapps/libraryfolders.vdf", "config/libraryfolders.vdf")) {
            val text =
                try {
                    Files.readString(resolve(relative))
                } catch (_: Exception) {
                    continue
                }
            for (path in text.vdfLibraryPaths()) {
                try {
                    out.add(Path.of(path))
                } catch (_: Exception) {}
            }
        }

        return out.toList()
    }

    private fun Path.findInstallInLibrary(): Path? {
        val steamapps = resolve("steamapps")
        val common = steamapps.resolve("common")
        val manifest =
            try {
                Files.readString(steamapps.resolve("appmanifest_70.acf"))
            } catch (_: Exception) {
                null
            }
        val installDir =
            manifest?.vdfValue(listOf("AppState", "installdir"))?.trim()?.takeIf { it.isNotEmpty() }
        val names = if (installDir != null) listOf(installDir, "Half-Life") else listOf("Half-Life")
        for (name in names.distinct()) {
            val candidate = common.resolve(name).normalize()
            if (looksInstalled(candidate)) return candidate.toAbsolutePath().normalize()
        }

        return null
    }

    private fun Map<String, String>.envVar(name: String): String? =
        entries
            .firstOrNull { it.key.equals(name, ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }

    private fun String.isMac(): Boolean = lowercase().contains("mac")

    private fun String.isWindows(): Boolean = lowercase().startsWith("windows")

    private fun String.vdfLibraryPaths(): List<String> {
        val out = LinkedHashSet<String>()
        for (index in 0..64) {
            val key = index.toString()
            val nested = vdfValue(listOf("libraryfolders", key, "path"))?.trim()
            if (!nested.isNullOrEmpty()) {
                out.add(nested)
                continue
            }

            val flat = vdfValue(listOf("libraryfolders", key))?.trim()
            if (!flat.isNullOrEmpty() && flat != key) out.add(flat)
        }

        return out.toList()
    }

    private fun String.vdfValue(path: List<String>): String? {
        if (path.isEmpty()) return null

        val tokens = vdfTokens()
        var depth = 0
        var matched = 0
        var index = 0
        while (index < tokens.size) {
            when (val token = tokens[index]) {
                VdfToken.Open -> depth += 1
                VdfToken.Close -> {
                    if (depth == matched && matched > 0) return null
                    if (depth > 0) depth -= 1
                }
                is VdfToken.Word -> {
                    val wanted =
                        depth == matched &&
                            matched < path.size &&
                            token.value.equals(path[matched], ignoreCase = true)
                    when (val next = tokens.getOrNull(index + 1)) {
                        is VdfToken.Word -> {
                            if (wanted && matched + 1 == path.size) return next.value
                            index += 1
                        }
                        VdfToken.Open -> if (wanted && matched + 1 < path.size) matched += 1
                        else -> {}
                    }
                }
            }
            index += 1
        }

        return null
    }

    private fun String.vdfTokens(): List<VdfToken> {
        val out = mutableListOf<VdfToken>()
        var index = 0
        while (index < length) {
            val character = this[index++]
            when {
                character == '{' -> out.add(VdfToken.Open)
                character == '}' -> out.add(VdfToken.Close)
                character == '"' -> {
                    val word = StringBuilder()
                    while (index < length) {
                        when (val next = this[index++]) {
                            '"' -> break
                            '\\' -> if (index < length) word.append(this[index++])
                            else -> word.append(next)
                        }
                    }
                    out.add(VdfToken.Word(word.toString()))
                }
                character == '/' && index < length && this[index] == '/' -> {
                    while (index < length) {
                        if (this[index++] == '\n') break
                    }
                }
                character.isWhitespace() -> {}
                else -> {
                    val word = StringBuilder().append(character)
                    while (index < length) {
                        val next = this[index]
                        if (next.isWhitespace() || next == '{' || next == '}' || next == '"') break
                        word.append(next)
                        index++
                    }
                    out.add(VdfToken.Word(word.toString()))
                }
            }
        }

        return out
    }
}

private sealed interface VdfToken {
    data class Word(val value: String) : VdfToken

    data object Open : VdfToken

    data object Close : VdfToken
}
