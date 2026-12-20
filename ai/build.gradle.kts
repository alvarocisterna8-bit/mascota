plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

// Guardarraíl por arquitectura: este módulo es Kotlin/JVM puro.
// No depende de Android, Compose ni del engine => no puede dibujar nada. Solo emite AssistantEnvelope.
dependencies {
    api(project(":forcegui-contract"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }
