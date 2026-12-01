plugins {
    // AGP 9 has built-in Kotlin, so org.jetbrains.kotlin.android is intentionally NOT applied.
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
