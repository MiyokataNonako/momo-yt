import java.io.FileInputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// :plugin-youtube — MOMO-YT, an add-on that plays a shared web-video link on the dash. It is NOT distributed on
// Google Play (it would not be allowed there) and is sideloaded like :plugin-aa.
//
// LICENCE: this module links NewPipeExtractor, which is GPL-3.0-or-later. Whoever distributes this add-on's APK
// must offer this module's source under the GPL too (see plugin-youtube/LICENSE.md). It talks to MOMO only through
// the plugin interface (:plugin-api, :projection), as a separate app; nothing of the extractor is in MOMO.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "com.garapendewe.momo.youtube"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.garapendewe.momo.plugin.youtube"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.2.1"
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            // A development copy installs beside the signed one (Android will not replace an app with one signed by
            // another key), so a change can be tried without touching the owner's install.
            applicationIdSuffix = ".dev"
        }
        release {
            // Shrunk, optimised and renamed by R8; unused resources dropped; info/debug logging removed
            // (proguard-rules.pro). releaseLike inherits all of it.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePropertiesFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
        // The release build as far as the code goes (not debuggable, shrunk like release), but signed with the debug
        // key and named like the development copy, so it replaces that copy on a test phone and talks to the
        // development MOMO. Never uploaded anywhere.
        create("releaseLike") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".dev"
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipeExtractor needs java.nio.file and friends below Android 13 (its README: desugar_jdk_libs_nio).
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

// --- A second, older copy of the extraction engine ---
//
// The current engine asks the video site as one kind of device, and the site refuses made-for-kids videos to it
// ("This video is not available"). Engine 0.26.1 asks differently and still gets them - but it can no longer read
// playlists, so it cannot simply replace the current one. Both are therefore linked: the current engine does the
// work, and the old one is asked only when the current one is refused a video (YtEngineOld).
//
// Two versions of one library cannot share class names, so the old one's classes are moved to another package
// (org.schabi.newpipe.oldextractor) while its jar is copied. Its own dependencies (JSON, HTML and script
// libraries) are the same ones the current engine brings, and are shared.
val oldEngine: Configuration by configurations.creating { isTransitive = false }

val relocateOldEngine by tasks.registering {
    val jars = oldEngine
    val out = layout.buildDirectory.file("old-engine/newpipe-extractor-old-relocated.jar")
    inputs.files(jars)
    outputs.file(out)
    doLast {
        val from = "org/schabi/newpipe/extractor/"
        val to = "org/schabi/newpipe/oldextractor/"
        val remapper = object : Remapper() {
            override fun map(internalName: String): String =
                if (internalName.startsWith(from)) to + internalName.removePrefix(from) else internalName
        }
        val target = out.get().asFile.apply { parentFile.mkdirs() }
        val seen = HashSet<String>()
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            jars.files.forEach { jar ->
                ZipFile(jar).use { source ->
                    source.entries().asSequence().filter { !it.isDirectory && !it.name.startsWith("META-INF/") }.forEach { entry ->
                        val name = if (entry.name.startsWith(from)) to + entry.name.removePrefix(from) else entry.name
                        if (!seen.add(name)) return@forEach
                        val bytes = source.getInputStream(entry).use { it.readBytes() }
                        zip.putNextEntry(ZipEntry(name))
                        if (name.endsWith(".class")) {
                            val writer = ClassWriter(0)
                            ClassReader(bytes).accept(ClassRemapper(writer, remapper), 0)
                            zip.write(writer.toByteArray())
                        } else {
                            zip.write(bytes)
                        }
                        zip.closeEntry()
                    }
                }
            }
        }
    }
}

dependencies {
    implementation(project(":plugin-api"))
    implementation(project(":slot-player"))
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    // The extraction engine. To follow a change on the video site's side, raise this version and rebuild.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    // The older engine, relocated (see above). JitPack has this version under "0.26.1"; its "v0.26.1" build failed.
    oldEngine("com.github.teamnewpipe:NewPipeExtractor:0.26.1")
    implementation(files(relocateOldEngine))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")
    testImplementation("junit:junit:4.13.2")
}
