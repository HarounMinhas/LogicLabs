plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}
android {
    namespace = "com.logiclabs.core.spice"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests.all {
            val hostJni = System.getenv("LOGICLABS_HOST_JNI")
            if (!hostJni.isNullOrBlank()) {
                it.systemProperty("logiclabs.requireNative", "true")
                it.systemProperty("java.library.path", hostJni)
            }
        }
    }
}
dependencies {
    api(project(":core-circuit"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}
