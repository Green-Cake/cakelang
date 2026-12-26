plugins {
    kotlin("jvm") version "2.4.0"
}

group = "org.crpth"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
    implementation(kotlin("reflect"))
}

kotlin {
    jvmToolchain(24)
}

tasks.test {
    useJUnitPlatform()
}

// IntelliJ のコンソールは UTF-8 で読むので、出力も UTF-8 にする（指定しないと Windows では Shift_JIS になり、文字化けする）
tasks.withType<JavaExec>().configureEach {
    jvmArgs("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}
