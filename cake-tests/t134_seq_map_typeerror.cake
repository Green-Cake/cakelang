let total@Seq<Int> -> Int: { xs | xs$sum }
#("a", "b")$map { s | s + "!" } ~ total ~ outln
