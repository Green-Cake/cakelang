import org.apache.tools.ant.filters.FixCrLfFilter
import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    kotlin("jvm") version "2.4.0"
}

group = "org.crpth" // 版は gradle.properties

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

// 配布する cake コマンドの入口。Java の版が古いことを知らせられるように、Java 8 向けにコンパイルする
val launcher: SourceSet by sourceSets.creating

tasks.named<JavaCompile>(launcher.compileJavaTaskName) {
    options.release = 8
    options.compilerArgs.add("-Xlint:-options")
    options.encoding = "UTF-8"
}

val launcherJar by tasks.registering(Jar::class) {
    archiveFileName = "launcher.jar"
    destinationDirectory = layout.buildDirectory.dir("launcher-jar")
    from(launcher.output)
}

tasks.jar {
    manifest { attributes("Implementation-Title" to "Cake", "Implementation-Version" to project.version) } // cake --version で使う
}

tasks.register<Zip>("dist") {
    group = "cake"
    description = "cake コマンドを build/dist/cake-版.zip に書き出す"
    archiveFileName = "cake-${project.version}.zip"
    destinationDirectory = layout.buildDirectory.dir("dist")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    filteringCharset = "UTF-8"
    val version = project.version.toString()
    into("cake-$version") {
        into("bin") {
            from("distribution/cake") {
                filter<FixCrLfFilter>("eol" to FixCrLfFilter.CrLf.newInstance("lf"))
                filePermissions { unix("755") }
            }
            from("distribution/cake.bat") { filter<FixCrLfFilter>("eol" to FixCrLfFilter.CrLf.newInstance("crlf")) }
        }
        into("lib") {
            from(launcherJar)
            from(tasks.jar) { rename { "cake.jar" } }
            from(configurations.runtimeClasspath.map { c -> c.filter { it.name.startsWith("kotlin-stdlib-2") } }) { rename { "kotlin-stdlib.jar" } }
        }
        into("licenses") { from("distribution/licenses") }
        into("examples") { from("playground/examples") { include("*.cake") } }
        from("LICENSE")
        from("distribution/README.md") { filter<ReplaceTokens>("tokens" to mapOf("version" to version)) }
    }
}

// ブラウザーで Cake を試すページ。playground/ のファイルと、処理系の jar を build/playground にそろえる
val playgroundJar by tasks.registering(Jar::class) {
    archiveFileName = "cake.jar"
    destinationDirectory = layout.buildDirectory.dir("playground-jar")
    from(sourceSets.main.get().output)
    from({ configurations.runtimeClasspath.get().filter { it.name.startsWith("kotlin-stdlib") }.map { zipTree(it) } }) {
        exclude("META-INF/**", "**/module-info.class")
    }
}

tasks.register<Sync>("playground") {
    group = "cake"
    description = "ブラウザーで Cake を試すページを build/playground に書き出す"
    from("playground")
    from(playgroundJar)
    into(layout.buildDirectory.dir("playground"))
}
