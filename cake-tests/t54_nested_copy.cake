let Look: [bins@Int, title@String]
let Style: [scale@Double, color@Maybe<String>]
let Chart: [look@Look, style@Style, kind@String] {
    let bins: { n, self | self ~ [look$bins: n] }
}
let c: ((1, "t") ~ Look, (1.0, Maybe.Null) ~ Style, "bar") ~ Chart
c ~ [look$bins: 5] ~ outln
c ~ [look$bins: 5, kind: "pie", look$title: "x", style$scale: 3] ~ outln
c ~ Chart[style$color: "red" ~ Maybe.Value] ~ outln
(9 ~ c$bins) ~ outln
c ~ outln
let Wrap: [inner@Chart, n@A!]
let w: (c, 1) ~ Wrap
w ~ [inner$look$bins: 7, n: "s"] ~ outln
let dyn: { r | r ~ [look$title: "dyn"] }
(c ~ dyn) ~ outln
let more: [look$bins: 42]
(c ~ more) ~ outln
let Any2: [v@_]
((c ~ Any2) ~ [v$look$bins: 8]) ~ outln
((3 ~ Any2) ~ [v$look$bins: 8]) ~ outln
