// 並びに足すときは Maybe に包まれないので、T? の Seq に T は足せない
let xs@Seq<Int?>: #(1 ~ Maybe.Value, Maybe.Null)
3 ~ xs$append ~ outln
