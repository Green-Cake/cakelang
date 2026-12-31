// 入れ子の漏れ: Value の中の 2 つ以上の列
(#(1) ~ Maybe.Value) ~ match { Value[#()] => 0; Value[#(a)] => a; Null => 1 } ~ outln
