package common

import java.util.Properties

/** Reads the app version written by the build */

object AppVersion {
    val current: String by lazy {
        AppVersion::class.java.getResourceAsStream("/version.properties")
            ?.use { Properties().apply { load(it) }.getProperty("version") }
            ?: "dev"
    }
}
