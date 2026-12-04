plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// :slot-player — the player an add-on uses to draw into the slot MOMO gives it (SlotProjector). It is a module of
// its own so that an add-on which only plays into a slot links this and nothing of :projection (the encoder, the
// grade, the status strip), and so that the source published with MOMO-YT is exactly what its APK contains.
android {
    namespace = "com.garapendewe.momo.slotplayer"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 36
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
}
