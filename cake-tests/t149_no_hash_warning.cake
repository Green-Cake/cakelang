// Eq を実装していますが、Hash がありません。
let Name: [text@String] {
    @Eq { impl let eq: { o, self | $text$toLowerCase = o$text$toLowerCase } }
}
// 警告が出ても正しく動く（hashCode はどの値も 0）
(#("Cake" ~ Name, "CAKE" ~ Name, "pie" ~ Name)$distinct$size, ("a" ~ Name) ~ java.util.Objects.hashCode) ~ seq ~ outln

