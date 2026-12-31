// 違う型どうしは、どちらにも @Ord があっても比べられない
let V: [a@Int] { @Ord { impl let compare: { o, self | $a - o$a } } }
let W: [a@Int] { @Ord { impl let compare: { o, self | $a - o$a } } }
(1 ~ V) < (2 ~ W) ~ outln
