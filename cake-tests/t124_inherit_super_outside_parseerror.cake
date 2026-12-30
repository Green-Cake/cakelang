// super は、親のある型（let T: [...] <- U[...]）の本体の中でのみ使えます
let U: [a@Int] { let f: { self | super$a } }
