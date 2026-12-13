package common

import java.util.Properties

object AppVersion {
    /** Version Gradle du projet, injectée dans version.properties par processResources. */
    val current: String by lazy {
        AppVersion::class.java.getResourceAsStream("/version.properties")
            ?.use { Properties().apply { load(it) }.getProperty("version") }
            ?: "dev"
    }
}
