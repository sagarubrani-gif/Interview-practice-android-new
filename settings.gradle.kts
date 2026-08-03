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
        // JitPack, for kotlin_speech_features (fbank feature extraction for the speaker
        // embedding pipeline). Not on Maven Central; this is its only distribution channel.
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "InterviewPractice"

include(":app")
