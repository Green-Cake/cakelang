// http.cake を、この計算機の中だけのサーバーで試す
use `http`
use com.sun.net.httpserver.*
use java.nio.charset.*

let Handler: [name@String] {
    @HttpHandler {
        impl let handle: { x, self |
            let path: x$getRequestURI$getPath
            let sent: (x$getRequestBody$readAllBytes$get, StandardCharsets.UTF_8) ~ java.lang.String<`[B`, Charset>
            path = "/slow" ~ if { (1000L ~ java.lang.Thread.sleep<Long>)$get }
            let text: path ~ match {
                "/user" => "{\"name\":\"Ann\",\"age\":30}"
                _ => x$getRequestMethod + " " + x$getRequestURI + " " + ("X-Name" ~ x$getRequestHeaders$getFirst) + " " + sent
            }
            let bytes: StandardCharsets.UTF_8 ~ text$getBytes<Charset>
            ("X-Server", $name) ~ x$getResponseHeaders$set
            (path = "/missing" ~ if { 404 } { 200 }, (bytes ~ collect)$size ~ toLong) ~ x$sendResponseHeaders ? unit
            bytes ~ x$getResponseBody$write<`[B`> ? unit
            x$close
        }
    }
}
let server: ((("127.0.0.1", 0) ~ java.net.InetSocketAddress<String, Int>, 0) ~ HttpServer.create)$get
("/", "cake" ~ Handler) ~ server$createContext
server$start
let base: "http://127.0.0.1:" + server$getAddress$getPort

let User: [name@String, age@Int]
let r: (base + "/user" ~ Http.get)$get
(r$status, r$ok, "x-SERVER" ~ r$header) ~ seq ~ outln
User ~ r$read ~ outln
(base + "/missing" ~ Http.get)$get ~ { m | m$status + " " + m$ok ~ outln }
(base + "/a", "こんにちは") ~ Http.post ~ { x | x$get$body ~ outln }
(base + "/b", ("Bob", 5) ~ User) ~ Http.postJson ~ { x | x$get$body ~ outln }
(base + "/c") ~ Http.delete ~ { x | x$get$body ~ outln }
let q: ("X-Name", "me") ~ (("PUT", (base + "/d", #("q": "a b")) ~ Http.withQuery) ~ Http.request)$header
("text" ~ q$body ~ Http.send)$get$body ~ outln
(0.2 ~ (("GET", base + "/slow") ~ Http.request)$timeout ~ Http.send) ~ match { Value[_] => "間に合った"; Error[_] => "時間切れ" } ~ outln
0 ~ server$stop
