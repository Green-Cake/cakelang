plugins {
    kotlin("jvm")
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly(kotlin("stdlib"))
}

kotlin {
    jvmToolchain(24)
    sourceSets.main {
        kotlin.srcDir(rootDir.resolve("../../src/main/kotlin"))
    }
}

sourceSets.main {
    resources.srcDir(rootDir.resolve("../../src/main/resources"))
}
