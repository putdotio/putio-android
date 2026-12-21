pluginManagement {
    repositories {
        System.getenv("PUTIO_MAVEN_CENTRAL_MIRROR")?.takeIf { it.isNotBlank() }?.let { mirror ->
            maven(mirror) { content { includeGroup("org.jetbrains.kotlin") } }
        }
        gradlePluginPortal()
    }
}

rootProject.name = "build-logic"

dependencyResolutionManagement {
    repositories {
        google()
        System.getenv("PUTIO_MAVEN_CENTRAL_MIRROR")?.takeIf { it.isNotBlank() }?.let { maven(it) }
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
