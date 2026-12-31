// Cake Pon Pon: Cake の game ライブラリの実装例
//
//   gradlew.bat -q -I docs/cake-dev.init.gradle.kts cake --args="run apps/ponpon/main.cake"

// AWT を使い始める前に、画面を使うことを決める
("java.awt.headless", "false") ~ java.lang.System.setProperty

use `game`
use `random`
use `ponpon`

((unit ~ Random.fresh) ~ PonPon.title, "Cake Pon Pon", PonPon.width, PonPon.height) ~ Game.run
