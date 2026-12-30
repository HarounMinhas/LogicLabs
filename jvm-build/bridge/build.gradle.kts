plugins { alias(libs.plugins.kotlin.jvm) }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
sourceSets.main { kotlin.srcDir("../../core-bridge/src/main/java") }
dependencies {
    implementation(project(":core-circuit"))
    implementation(project(":core-digital"))
    implementation(libs.kotlinx.coroutines.core)
}
