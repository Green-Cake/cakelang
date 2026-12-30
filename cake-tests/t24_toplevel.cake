var count: 0
let fs: #(1, 2, 3) ~ collect ~ map { k | { count: count + k; count } }
(fs ~ map { f | unit ~ f }) ~ outln
count ~ outln
var acc: ""
#("a", "b", "c") ~ collect ~ for { w |
    let up: w$toUpperCase
    acc: acc + up
}
acc ~ outln
let lazySeq: #(count + 100, count + 200)
count: 1000
(lazySeq ~ collect) ~ outln
let show<Int>: { x | "int " + x + " / count " + count }
5 ~ show ~ outln
namespace Counter {
    var n: 0
    let bump: { n: n + 1; n }
}
unit ~ Counter.bump
(unit ~ Counter.bump) ~ outln
var closures@Seq: #(0, 0) ~ collect
(1, 3) ~ irange ~ for { i | closures: closures + { i * 10 } }
((2, closures) ~ drop! ~ map { f | unit ~ f }) ~ outln
let typed@Int: 41
var t2@Int: typed + 1
t2 ~ outln
