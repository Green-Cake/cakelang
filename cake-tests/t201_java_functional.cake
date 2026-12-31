// Cake の関数を、Java の関数型 interface の引数に直接渡す
use java.util.Comparator
use java.util.ArrayList
use java.util.concurrent.Executors
use java.util.stream.IntStream

let t: { "thread" ~ outln } ~ java.lang.Thread
t$start
t$join
let xs: unit ~ ArrayList
#("ccc", "a", "bb") ~ for { w | w ~ xs$add }
{ a@String, b@String | a$length - b$length } ~ xs$sort
xs ~ outln
let byLen: { a@String, b@String | a$length - b$length } ~ Comparator
byLen$reversed ~ xs$sort
xs ~ outln
(byLen, Comparator) ~ is ~ outln
(xs, { a@String, b@String | b ~ a$compareTo }) ~ java.util.Collections.sort
xs ~ outln
let ex: 1 ~ Executors.newFixedThreadPool
let fu: { 1 + 2 } ~ ex$submit
fu$get ~ outln
ex$shutdown
({ i | i * i } ~ ((1, 5) ~ IntStream.range)$map)$sum ~ outln
let m: unit ~ java.util.HashMap
("a", { k | k + "!" }) ~ m$computeIfAbsent ~ outln
("a", 5, { p, q | (p ~ str) + q }) ~ m$merge ~ outln
{ k, v | (k, v) ~ seq ~ outln } ~ m$forEach
let f: { x | x + 1 } ~ java.util.function.Function
(1 ~ f$apply) ~ outln
let add: { a@Int, b@Int | a + b }
((3, 4) ~ (add ~ java.util.function.BinaryOperator)$apply) ~ outln
