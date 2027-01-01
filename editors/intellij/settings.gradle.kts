plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
rootProject.name = "cakelang-intellij"

// Cake の処理系。ソースは、リポジトリの src/main をそのまま使う
include("cake")
