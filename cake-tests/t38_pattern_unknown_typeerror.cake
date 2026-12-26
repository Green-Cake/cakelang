(1 ~ Maybe.Value) ~ match {
    Value[x] => x ~ outln
    Nothing => "?" ~ outln
}
