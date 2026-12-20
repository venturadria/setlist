import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Firma: el keystore vive FUERA del repo, en ~/.setlist-signing/
val signingProps = Properties().apply {
    val f = File(System.getProperty("user.home"), ".setlist-signing/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val appVersionCode = 6
val appVersionName = "1.2.0"

android {
    namespace = "com.venturadria.setlist"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.venturadria.setlist"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "GITHUB_REPO", "\"venturadria/setlist\"")
        buildConfigField("String", "DATA_REPO", "\"venturadria/setlist-datos\"")
    }

    signingConfigs {
        if (signingProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/seed").get().asFile)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Los setlists del repo se empaquetan dentro de la APK (funciona sin internet desde el primer arranque)
val copySeed by tasks.registering(Copy::class) {
    from(rootProject.file("setlists")) { include("*.json") }
    into(layout.buildDirectory.dir("generated/seed/setlists"))
}
tasks.named("preBuild") { dependsOn(copySeed) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // org.json real (el de android.jar en los tests es un stub)
}
