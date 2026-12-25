import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// GeckoView's omni artifact bundles the native Glean implementation. Prefer it over
// the standalone glean-native module pulled transitively by Android Components.
configurations.configureEach {
    resolutionStrategy.capabilitiesResolution.withCapability("org.mozilla.telemetry:glean-native") {
        select("org.mozilla.geckoview:geckoview-omni:162.0.20261214154921")
    }
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { stream ->
        localProperties.load(stream)
    }
}

val allAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val onlyAbi: String? = providers.gradleProperty("onlyAbi").orNull?.takeIf { it in allAbis }
val buildAbis = onlyAbi?.let { listOf(it) } ?: allAbis
val skipMinify = providers.gradleProperty("skipMinify").isPresent
val ciVersionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull()
val ciVersionName = providers.gradleProperty("versionName").orNull?.takeIf { it.isNotBlank() }
// Experimental compatibility path: reuse the OAuth client configuration currently used by
// Firefox for Android (Fenix). Mozilla does not document this as supported for third-party apps;
// keep both values overridable so a dedicated ModaFox registration can replace them later.
val fxaClientId = providers.gradleProperty("fxaClientId").orNull
    ?: localProperties.getProperty("fxa.clientId")
    ?: "a2270f727f45f648"
val fxaRedirectUri = providers.gradleProperty("fxaRedirectUri").orNull
    ?: localProperties.getProperty("fxa.redirectUri")
    ?: "urn:ietf:wg:oauth:2.0:oob:oauth-redirect-webchannel"
if (fxaClientId.isNotEmpty()) require(fxaClientId.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid fxaClientId" }
if (fxaRedirectUri.isNotEmpty()) require(fxaRedirectUri.matches(Regex("[A-Za-z0-9:/._-]+"))) { "Invalid fxaRedirectUri" }
val fxaClientIdLiteral = "\"$fxaClientId\""
val fxaRedirectUriLiteral = "\"$fxaRedirectUri\""

android {
    namespace = "org.modafox.browser"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "org.modafox.browser"
        minSdk = 26
        targetSdk = 37
        versionCode = ciVersionCode ?: 1070199
        versionName = ciVersionName ?: "1.7.1"
        buildConfigField("String", "FXA_CLIENT_ID", fxaClientIdLiteral)
        buildConfigField("String", "FXA_REDIRECT_URI", fxaRedirectUriLiteral)
    }

    val hasSigningConfig = localProperties.getProperty("signingConfig.storePassword") != null

    if (hasSigningConfig) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(localProperties.getProperty("signingConfig.storeFile", "app/release_keystore.jks"))
                storePassword = localProperties.getProperty("signingConfig.storePassword")
                keyAlias = localProperties.getProperty("signingConfig.keyAlias")
                keyPassword = localProperties.getProperty("signingConfig.keyPassword")
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    flavorDimensions += "distribution"

    productFlavors {
        create("github") {
            dimension = "distribution"
            buildConfigField("boolean", "IS_FOSS", "false")
        }
        create("foss") {
            dimension = "distribution"
            buildConfigField("boolean", "IS_FOSS", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = !skipMinify
            isShrinkResources = !skipMinify
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "UPDATE_CHANNEL", "\"stable\"")
            manifestPlaceholders["appLabel"] = "@string/app_name"
            if (hasSigningConfig) {
                signingConfig = signingConfigs["release"]
            }
        }
        create("dev") {
            applicationIdSuffix = ".dev"
            isDebuggable = false
            isMinifyEnabled = !skipMinify
            isShrinkResources = !skipMinify
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            matchingFallbacks += listOf("release")
            buildConfigField("String", "UPDATE_CHANNEL", "\"beta\"")
            manifestPlaceholders["appLabel"] = "ModaFox Dev"
            if (hasSigningConfig) {
                signingConfig = signingConfigs["release"]
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
            buildConfigField("String", "UPDATE_CHANNEL", "\"stable\"")
            manifestPlaceholders["appLabel"] = "@string/app_name"
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*buildAbis.toTypedArray())
            isUniversalApk = onlyAbi == null
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += listOf("META-INF/INDEX.LIST", "META-INF/io.netty.versions.properties")
        }
    }

    bundle {
        language {
            enableSplit = false
        }
    }
}

abstract class GenerateShortcutsXmlTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val templateFile: RegularFileProperty

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputDirectory
    abstract val outputResDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val outFile = outputResDir.get().asFile.resolve("xml/shortcuts.xml")
        outFile.parentFile.mkdirs()
        outFile.writeText(
            templateFile.get().asFile.readText()
                .replace("@APPLICATION_ID@", applicationId.get())
        )
    }
}

androidComponents {
    onVariants { variant ->
        val taskProvider = tasks.register<GenerateShortcutsXmlTask>(
            "generate${variant.name.replaceFirstChar { it.uppercaseChar() }}ShortcutsXml"
        ) {
            templateFile.set(layout.projectDirectory.file("src/main/res-templates/xml/shortcuts.xml"))
            applicationId.set(variant.applicationId)
        }
        variant.sources.res?.addGeneratedSourceDirectory(
            taskProvider,
            GenerateShortcutsXmlTask::outputResDir
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.browser:browser:1.10.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("org.mozilla.geckoview:geckoview-omni:162.0.20261214154921")
    implementation("org.mozilla.components:browser-engine-gecko:162.0.1")
    // These concept APIs are referenced by the public supertypes of the engine and Places stores.
    implementation("org.mozilla.components:concept-engine:162.0.1")
    implementation("org.mozilla.components:concept-toolbar:162.0.1")
    implementation("org.mozilla.components:concept-fetch:162.0.1")
    implementation("org.mozilla.components:browser-state:162.0.1")
    implementation("org.mozilla.components:feature-accounts:162.0.1")
    // Reuse Mozilla Fenix's native camera scanner for Firefox Sync QR pairing.
    implementation("org.mozilla.components:feature-qr:162.0.1")

    // Mozilla Firefox Account + Sync components. Keep all Android Components artifacts on one release.
    implementation("org.mozilla.components:service-firefox-accounts:162.0.1")
    implementation("org.mozilla.components:browser-storage-sync:162.0.1")
    implementation("org.mozilla.components:service-sync-logins:162.0.1")
    implementation("org.mozilla.components:service-sync-autofill:162.0.1")
    implementation("org.mozilla.components:support-appservices:162.0.1")
    implementation("org.mozilla.components:lib-fetch-httpurlconnection:162.0.1")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.2.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:image:4.6.2")
    implementation("com.j256.simplemagic:simplemagic:1.17")
    implementation("com.caverock:androidsvg-aar:1.4")
    implementation("androidx.activity:activity-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-service:2.11.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("androidx.media3:media3-common:1.11.1")
    implementation("androidx.media3:media3-muxer:1.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material3.adaptive:adaptive")
    implementation("androidx.compose.material3.adaptive:adaptive-layout")
    implementation("androidx.compose.material3.adaptive:adaptive-navigation")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("com.google.zxing:core:3.6.0")
    implementation("androidx.camera:camera-core:1.7.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
