import org.jetbrains.kotlin.gradle.dsl.JvmTarget

buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("com.android.tools.build:gradle:9.5.3")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    id("com.android.application") version "9.5.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

android {
    namespace = "app.orbit.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.orbit.android"
        minSdk = 24
        targetSdk = 35
        // CI passes -PbuildNumber (major*1000000 + minor*1000 + patch) and -PversionName (for example
        // 0.1.3); update checks compare the number.
        versionCode = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.0.0-dev"
    }

    // A fixed signing key is what lets Android install an update over the installed app.
    // CI supplies it through these variables; without them the normal debug key is used.
    val updateKeystore = System.getenv("ORBIT_KEYSTORE_PATH")
    if (!updateKeystore.isNullOrBlank()) {
        signingConfigs {
            create("orbit") {
                storeFile = file(updateKeystore)
                storePassword = System.getenv("ORBIT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ORBIT_KEY_ALIAS")
                keyPassword = System.getenv("ORBIT_KEY_PASSWORD")
            }
        }
        buildTypes {
            getByName("debug") { signingConfig = signingConfigs.getByName("orbit") }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Android before 10 has no TLS 1.3 in the system; Orbit Link needs it.
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    // Scans the pairing QR code inside the app; the scanner itself runs in Google Play services.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
