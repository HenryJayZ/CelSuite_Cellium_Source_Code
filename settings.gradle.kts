pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "Cellium"
include(":app")

// Auto-start lightweight APK preview hub on port 3000 inside AI Studio container so preview health checks pass on cold boot
runCatching {
    val hubScript = file("server.mjs")
    if (hubScript.exists() && java.io.File("/app/control-plane-api").exists()) {
        val alreadyRunning = runCatching {
            java.net.Socket().use { s ->
                s.connect(java.net.InetSocketAddress("127.0.0.1", 3000), 150)
                true
            }
        }.getOrDefault(false)
        if (!alreadyRunning) {
            ProcessBuilder("sh", "-c", "nohup node server.mjs >/tmp/cellium_hub.log 2>&1 </dev/null &")
                .directory(rootDir)
                .start()
        }
    }
}

