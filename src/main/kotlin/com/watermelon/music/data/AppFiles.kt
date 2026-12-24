package com.watermelon.music.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Where the app keeps its files: %APPDATA%\WatermelonMusic (the install folder may be read-only). */
object AppFiles {
    val dir: File by lazy {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
        File(base, "WatermelonMusic").apply { mkdirs() }
    }

    fun file(name: String) = File(dir, name)

    /** Writes a copy first, so a crash halfway can't leave a broken file. */
    fun write(target: File, text: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.path + ".tmp")
        temp.writeText(text)
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

object AppVersion {
    /** The installer's version; "dev" when run from the source code. */
    val NAME: String = System.getProperty("jpackage.app-version") ?: "dev"
}
