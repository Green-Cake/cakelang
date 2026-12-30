// 子の Seq は親の Seq の場所に渡せるが、逆はできない
let Animal: [name@String]
let Dog: [name@String, age@Int] <- Animal[name]
let ages@Seq<Dog> -> Seq<Int>: { ds | ds$map { d | d$age } }
#("tama" ~ Animal) ~ ages ~ outln
