plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
sourceSets.main {
    kotlin.srcDir("../../core-data/src/main/java")
    kotlin.include("**/SharedProjectCodec.kt", "**/ProjectSettings.kt", "**/CircuitProjectCodec.kt", "**/ProjectPersistence.kt", "**/CircuitShareBytecode.kt", "**/LegacyProjectMigration.kt", "**/ProjectModelProjection.kt", "**/ProjectFileIO.kt", "**/Ad200SimulationMapping.kt", "**/EducationalSimulationEngine.kt", "**/DigitalSimulationEngine.kt")
}
sourceSets.test { kotlin.srcDir("../../core-data/src/test/java"); kotlin.include("**/SharedProjectCodecTest.kt", "**/EditorProjectMetadataTest.kt", "**/LegacyProjectMigrationTest.kt", "**/ProjectPersistenceRoundTripTest.kt", "**/ProjectFileIOTest.kt", "**/CircuitProjectCodecTest.kt", "**/Ad200SimulationMappingTest.kt", "**/EducationalSimulationEngineTest.kt", "**/DigitalSimulationEngineTest.kt") }
dependencies {
    implementation(project(":core-circuit"))
    implementation(project(":core-digital"))
    implementation(project(":jvm-bridge"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}
