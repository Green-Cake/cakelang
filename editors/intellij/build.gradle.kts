import java.util.Properties
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    kotlin("jvm") version "2.4.0"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "org.crpth"
// 版は、処理系と同じ（リポジトリの gradle.properties）
version = Properties().apply { rootDir.resolve("../../gradle.properties").inputStream().use(::load) }.getProperty("version")

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

// .cake を実行するときに、処理系と一緒に使う Kotlin の標準ライブラリ
val cakeRuntime: Configuration by configurations.creating

dependencies {
    implementation(project(":cake"))
    cakeRuntime(kotlin("stdlib"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.opentest4j:opentest4j:1.3.0")
    intellijPlatform {
        // 手元の IntelliJ を使うなら、-Pidea=フォルダー か ~/.gradle/gradle.properties の idea=フォルダー。なければダウンロードする
        val local = providers.gradleProperty("idea")
        if (local.isPresent) local(local) else intellijIdea("2026.3")
        testFramework(TestFrameworkType.Platform)
        pluginVerifier()
    }
}

kotlin {
    jvmToolchain(25) // IntelliJ 2026.1 からは Java 25 で動く
}

intellijPlatform {
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "261"
            untilBuild = provider { null }
        }
    }
    // verifyPlugin で相性を調べる IDE。-PverifyIdes=フォルダー;フォルダー でも選べる
    pluginVerification {
        ides {
            val folders = providers.gradleProperty("verifyIdes").orNull
            if (folders != null) folders.split(';').forEach { local(it) } else recommended()
        }
    }
}

tasks {
    withType<org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask> {
        from(cakeRuntime) {
            include("kotlin-stdlib-*.jar")
            into(pluginName.map { "$it/runtime" })
        }
        from(rootDir.resolve("../../LICENSE")) { into(pluginName) }
        from(rootDir.resolve("../../distribution/licenses")) { into(pluginName.map { "$it/licenses" }) }
    }
    test {
        systemProperty("cake.repository", rootDir.resolve("../..").canonicalPath)
    }
}
