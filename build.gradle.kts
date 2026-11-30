buildscript {
    repositories { google(); mavenCentral() }
    dependencies {
        // Neueres D8/R8: LiteRT-LM wird mit Java 25 gebaut (Klassenformat 69)
        classpath("com.android.tools:r8:+")
    }
}

plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
}
