// IntelliJ を使わずに、コマンドラインから Cake を動かすための補助スクリプト（build.gradle.kts は変えない）。
//
//   gradlew.bat -q -I docs/cake-dev.init.gradle.kts parity
//   gradlew.bat -q -I docs/cake-dev.init.gradle.kts javaapi
//     どちらも、-Pstrict を付けると、不一致があれば失敗で終わる（.github/workflows/tests.yml で使う）
//   gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="run cake-tests/t01_basic.cake"
//   gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="run t25_dataframe.cake" -Pcwd=cake-tests

rootProject {
    afterEvaluate {
        val launcher = extensions.getByType<JavaToolchainService>()
            .launcherFor(extensions.getByType<JavaPluginExtension>().toolchain) // jvmToolchain の JDK（書かないと Gradle を動かしている JDK になる）
        val sets = extensions.getByType<SourceSetContainer>()

        fun JavaExec.common() {
            group = "cake"
            javaLauncher.set(launcher)
            jvmArgs("-Xss8m", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-Djava.awt.headless=true")
            workingDir = file(findProperty("cwd") ?: ".")
            if (project.hasProperty("strict")) systemProperty("cake.strict", "true")
        }

        tasks.register<JavaExec>("cake") {
            description = "Cake の入口（main.kt）を実行する。引数は --args=\"itr|check|run|jar ファイル\""
            classpath = sets["main"].runtimeClasspath
            mainClass.set("org.crpth.cake.MainKt")
            common()
        }

        tasks.register<JavaExec>("javaapi") {
            description = "java-tests/ の Cake を jar に書き出し、Java のコードから使って出力を比べる"
            classpath = sets["test"].runtimeClasspath
            mainClass.set("org.crpth.cake.JavaApiCheckKt")
            common()
        }

        tasks.register<JavaExec>("parity") {
            description = "cake-tests/ の全テストを、インタプリタとコンパイル版で比べる"
            classpath = sets["test"].runtimeClasspath
            mainClass.set("org.crpth.cake.ParityCheckKt")
            common()
            jvmArgs("-XX:-OmitStackTraceInFastThrow") // 何度も起きた例外の説明（/ by zero など）を、JVM が省かないようにする
        }
    }
}
