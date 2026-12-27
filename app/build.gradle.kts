import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val suiteSigningProps = Properties().apply {
    val f = File(System.getProperty("user.home"), ".android/lens-suite.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
val suiteStoreFilePath: String? = System.getenv("LENS_KEYSTORE_PATH") ?: suiteSigningProps.getProperty("storeFile")
val hasUnifiedKeystore = !suiteStoreFilePath.isNullOrBlank() && File(suiteStoreFilePath).isFile

android {
    namespace = "com.lenshub.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.lenshub.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 5
        versionName = "5.0.0"
    }
    signingConfigs {
        if (hasUnifiedKeystore) {
            create("lensSuite") {
                storeFile = File(suiteStoreFilePath!!)
                storePassword = System.getenv("LENS_KEYSTORE_PASSWORD") ?: suiteSigningProps.getProperty("storePassword")
                keyAlias = System.getenv("LENS_KEY_ALIAS") ?: suiteSigningProps.getProperty("keyAlias")
                keyPassword = System.getenv("LENS_KEY_PASSWORD") ?: suiteSigningProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Uses unified personal lens-suite.jks when configured; falls back to shared debug key.
            signingConfig = if (hasUnifiedKeystore) {
                signingConfigs.getByName("lensSuite")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))
    implementation(project(":ui"))
    implementation(project(":platform"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.biometric)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)
}
