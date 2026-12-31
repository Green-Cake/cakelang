// 組み込みの型に足すメンバーは、namespace や関数の中に書いても、その型に付く
namespace A {
    namespace String { let shout: { self | self + "!" } }
    let xs@Seq<Int>: #(1, 2)
    let s@String: "a"
    let f: { xs@Seq<String> | xs$map { x | x$shout } }
}
#("a", "b") ~ A.f ~ outln
A.s$shout ~ outln
namespace B {
    use `text`
    let g@String -> Seq<String>: { s | s$words }
}
"a b" ~ B.g ~ outln
