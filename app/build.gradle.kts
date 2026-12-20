import java.util.Properties

plugins {
    id("com.android.application")
}

val signingProperties = Properties()
val signingPropertiesPath =
    System.getenv("MD_READER_KEYSTORE_PROPERTIES")
        ?: rootProject.file("keystore.properties").absolutePath
val signingPropertiesFile = file(signingPropertiesPath)
if (signingPropertiesFile.exists()) {
    signingPropertiesFile.inputStream().use(signingProperties::load)
}

fun signingValue(environmentName: String, propertyName: String): String? =
    System.getenv(environmentName)?.takeIf { it.isNotBlank() }
        ?: signingProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("MD_READER_KEYSTORE_FILE", "storeFile")
val releaseStorePassword = signingValue("MD_READER_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("MD_READER_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("MD_READER_KEY_PASSWORD", "keyPassword")
val releaseSigningReady =
    listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
        .all { !it.isNullOrBlank() }

android {
    namespace = "io.github.xzhsxgit.markdownreader"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.xzhsxgit.markdownreader"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = rootProject.file(requireNotNull(releaseStoreFile))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
}
