plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("kotlin-parcelize")
}

// :plugin-api — the thin, neutral MOMO plugin contract: page metadata (PluginPage), the open-page action
// + meta-data keys (PluginContract), and the external bound-service shape (IPluginHost AIDL + DashFormat),
// declared for Phase 5. It depends on NOTHING (no :core, no Material) so an external plugin APK can link it
// alone; the host (:app) and the in-process feature modules depend on it.
android {
    namespace = "com.garapendewe.momo.plugin"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 36
        consumerProguardFiles("consumer-rules.pro")
    }

    buildFeatures {
        aidl = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
