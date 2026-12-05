import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "tv.myliststv.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.myliststv.launcher"
        minSdk = 24
        targetSdk = 34
        // CI passes -PbuildNumber=<run number>, so every published build is newer than the last and matches its release tag.
        val build = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.${1 + build / 100}.${build % 100}"   // 0.1.99, then 0.2.0 (see data/Version.kt)
        // 32-bit first: many cheap boxes run a 32-bit userland on a 64-bit chip.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        // Tracking app ids (Trakt, Simkl, MDBList): from the environment (CI secrets), -P, or local.properties. Public identifiers, never in git; empty means that service shows "not set up".
        val local = Properties().also { p -> rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { p.load(it) } }
        for (k in listOf("TRAKT_CLIENT_ID", "SIMKL_CLIENT_ID", "MDBLIST_CLIENT_ID")) {
            val v = (System.getenv(k) ?: project.findProperty(k) as String? ?: local.getProperty(k) ?: "").trim().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            buildConfigField("String", k, "\"$v\"")
        }
    }
    buildFeatures { buildConfig = true }

    // One fixed key for sideloaded builds, so every build installs over the last one.
    // It is the standard public "android" debug key, not a secret. Use a private key if this ever goes to a store.
    // The private release key, when the build is given it (the release workflow does, from GitHub secrets). Without it the builds keep using the public key above.
    val releaseStore = System.getenv("RELEASE_KEYSTORE")
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore"); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
        if (!releaseStore.isNullOrEmpty()) create("release") {
            storeFile = file(releaseStore); storePassword = System.getenv("RELEASE_STORE_PASSWORD"); keyAlias = System.getenv("RELEASE_KEY_ALIAS"); keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug") }   // same key as the published release build, so either installs over the other
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    // BouncyCastle (network shares) and JSpecify (annotations the newer androidx libraries bring) carry the same Java 9 OSGi manifest; Android never reads it.
    packaging { resources { excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF" } }
}

dependencies {
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    // The website's generated collection pictures are SVG, which Android cannot draw by itself.
    implementation("com.caverock:androidsvg-aar:1.4")
    // Files: playing a video from a NAS or another computer on the network (SMB).
    implementation("com.hierynomus:smbj:0.14.0")
    implementation("androidx.core:core-ktx:1.16.0")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    // Software sound decoders (DTS, TrueHD, E-AC3 and more) for what the TV's own chips cannot play. Jellyfin builds this against each Media3 release.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")
}

dependencies {
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.7.0")
}

dependencies {
    implementation("androidx.tvprovider:tvprovider:1.1.0")
}
