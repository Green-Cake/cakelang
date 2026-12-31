let Vec: [x@Double] { @Add { impl let add: { o, self | ($x + o$x) ~ Vec } } }
((1.0 ~ Vec) + 1) ~ outln   // Vec に数は足せない
