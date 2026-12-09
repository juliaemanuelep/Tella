plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

val stableStorePath = System.getenv("TELLA_KEYSTORE_PATH")
val stableStorePassword = System.getenv("TELLA_KEYSTORE_PASSWORD")
val stableKeyAlias = System.getenv("TELLA_KEY_ALIAS")
val stableKeyPassword = System.getenv("TELLA_KEY_PASSWORD")
val hasStableSigning = !stableStorePath.isNullOrBlank() &&
    !stableStorePassword.isNullOrBlank() &&
    !stableKeyAlias.isNullOrBlank() &&
    !stableKeyPassword.isNullOrBlank()
val appVersionCode = System.getenv("APP_VERSION_CODE")?.toIntOrNull() ?: 2

android {
    namespace = "com.juliaemanuelep.tella"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.juliaemanuelep.tella"
        minSdk = 24
        targetSdk = 36
        versionCode = appVersionCode
        versionName = "2.0.$appVersionCode"
    }

    signingConfigs {
        if (hasStableSigning) {
            create("stable") {
                storeFile = file(stableStorePath!!)
                storePassword = stableStorePassword
                keyAlias = stableKeyAlias
                // PKCS12 no Java usa a senha do keystore também para desbloquear a chave privada.
                keyPassword = stableStorePassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:34.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
