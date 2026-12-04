// Top-level build file for CelSuite Cellium (native Kotlin rebuild).
plugins {
    // Pinned to the versions present in the offline kit cache
    // (kotlin_android_patterns.md §1) - never bump without seeding the cache.
    id("com.android.application") version "8.5.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.0" apply false
}
