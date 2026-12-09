pluginManagement {
    includeBuild("build-logic")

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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.termux.termux-app") }
        }
        exclusiveContent {
            forRepository { maven(uri("sdk/aoq/m2")) }
            filter { includeGroup("com.alibaba.aoq") }
        }
    }
}

rootProject.name = "asssistantai"
includeBuild("sdk/e2b") { name = "e2b-sdk" }
include(":domain:sandbox")
include(":data:sandbox")
include(":feature:sandbox")
include(":app")
include(":environment-runtime")
include(":baselineprofile")
include(":domain:environment")
include(":data:environment")
include(":feature:environment")
include(":domain:modelcatalog")
include(":domain:assistant")
include(":domain:conversation")
include(":domain:voice")
include(":domain:modelaccess")
include(":core:common")
include(":core:apk")
include(":core:audio")
include(":core:testing")
include(":core:security")
include(":core:notifications")
include(":core:storage")
include(":data:modelcatalog")
include(":core:network")
include(":data:modelaccess")
include(":data:voice")
include(":data:assistant")
include(":data:conversation")
include(":core:designsystem")
include(":domain:mcp")
include(":domain:workfiles")
include(":domain:permissions")
include(":domain:toolauthorization")
include(":domain:skills")
include(":domain:appupdate")
include(":domain:logging")
include(":data:logging")
include(":domain:plugin")
include(":domain:recommendation")
include(":domain:memory")
include(":domain:appearance")
include(":domain:workspace")
include(":domain:mobileuse")
include(":data:mcp")
include(":data:workfiles")
include(":data:permissions")
include(":data:toolauthorization")
include(":data:skills")
include(":data:agent")
include(":data:appupdate")
include(":data:workspace")
include(":data:mobileuse")
include(":feature:modelsettings")
include(":feature:mcp")
include(":feature:a2a")
include(":feature:permissions")
include(":feature:settings")
include(":feature:skills")
include(":feature:chat")
include(":feature:assistant")
include(":feature:plugin")
include(":feature:recommendation")
include(":feature:memory")
include(":feature:mobileuse")
include(":plugin-api")
include(":data:plugin")
include(":data:recommendation")
include(":data:memory")
include(":data:appearance")
include(":plugins:zhihu")
include(":plugins:maps")
include(":plugins:spotify")
include(":plugins:xiaohongshu")
include(":plugins:v2ex")
include(":plugins:weibo")

include(":domain:a2ui")
include(":data:a2ui")

include(":domain:a2a")
include(":data:a2a")

include(":domain:appfunction")
include(":data:appfunction")
include(":feature:appfunction")

include(":plugins:netease")
