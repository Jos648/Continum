plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // Pure Kotlin standard library only — zero external, Android, or network dependencies.
}
