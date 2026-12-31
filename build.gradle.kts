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
