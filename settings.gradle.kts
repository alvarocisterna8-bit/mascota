pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "MascotaAsistente"

// Módulos = guardarraíles por arquitectura:
//  - forcegui-contract: Kotlin puro. Único lugar donde se pueden *crear* objetos renderizables.
//  - ai:                Kotlin puro. Solo ve el contrato; no tiene Android, ni Compose, ni el engine.
//  - app:               Android. Overlay, voz, wake word y renderers Compose.
include(":forcegui-contract", ":ai", ":app")
