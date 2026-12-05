import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Versión = número de commits en git: crece sola con cada commit, igual en el PC y en GitHub.
val gitCommitCount: Int = runCatching {
    providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
        .standardOutput.asText.get().trim().toInt()
}.getOrDefault(1)

// Llave de firma: en el PC desde keystore.properties; en GitHub Actions desde variables de entorno.
val keyProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signing(prop: String, env: String): String? = System.getenv(env) ?: keyProps.getProperty(prop)

val updateRepo: String = (findProperty("r1.updateRepo") as String?).orEmpty()

android {
    namespace = "com.r1proviewer.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.r1proviewer.app"
        minSdk = 26
        targetSdk = 35
        versionCode = gitCommitCount
        versionName = "1.0.$gitCommitCount"
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    signingConfigs {
        create("release") {
            val store = signing("storeFile", "R1_KEYSTORE")
            if (store != null) {
                storeFile = rootProject.file(store)
                storePassword = signing("storePassword", "R1_KEYSTORE_PASSWORD")
                keyAlias = signing("keyAlias", "R1_KEY_ALIAS")
                keyPassword = signing("keyPassword", "R1_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // HTTP: OkHttp permite usar el socketFactory de la red Wi-Fi del intercomunicador
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Reproductor de video (streaming progresivo)
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.6.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.6.1") // vista en vivo
    // Recortar clips para compartir
    implementation("androidx.media3:media3-transformer:1.6.1")
    implementation("androidx.media3:media3-effect:1.6.1")

    testImplementation("junit:junit:4.13.2")
}
