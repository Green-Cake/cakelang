package org.crpth.cake

/** インタプリタの関数の呼び出しを見張り、INTERVAL ごとに pulse を呼ぶ。pulse が例外を投げれば、実行が止まる */
class CallWatch(private val pulse: () -> Unit) {
    private var depth = 0
    private var count = 0
    private var last = System.nanoTime()

    /** いちばん深く呼んだときの深さ */
    var deepest = 0
        private set

    fun enter() {
        if (++count and 63 == 0 && System.nanoTime() - last >= INTERVAL) {
            pulse()
            last = System.nanoTime()
        }
        if (++depth > deepest) deepest = depth
    }

    fun exit() { depth-- }

    private companion object { const val INTERVAL = 100_000_000L } // 100 ミリ秒
}
