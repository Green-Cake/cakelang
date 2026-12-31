// HTTP の通信（送るほう）
//
//   use `http`
//   "https://example.com" ~ Http.get ~ match {
//       Value[r] => (r$status + " " + r$body)
//       Error[e] => "つながらない: " + e$getMessage
//   }
//   (url, #("name": "Ann")) ~ Http.postJson          JSON を送る。レコードもそのまま渡せる
//
//   ("PUT", url) ~ Http.request                      細かく決めるとき
//       ~ { q | ("Accept", "text/plain") ~ q$header }
//       ~ { q | "本文" ~ q$body }
//       ~ { q | 5.0 ~ q$timeout }
//       ~ Http.send
//
// 結果は Result。つながらない、時間切れ、URL の間違いは Error になる。
// 404 や 500 は返事が来ているので Value で、$ok が false になる。
use `json`

namespace Http {
    let Response: [status@Int, headers@Dict<String, String>, body@String, url@String] {
        let ok@Self -> java.lang.Boolean: { self | $status >= 200 && $status < 300 }
        // 名前の大文字と小文字は区別しない
        let header@String -> Self -> String?: { name, self | name$toLowerCase<> ~ $headers$get }
        let json@Self -> Result<Json>: { self | $body ~ Json.parse }
        // 型 t の値として読む
        let read@Type<T!> -> Self -> Result<T!>: { t, self | ($body, t) ~ Json.read }
    }

    // seconds は、待つ時間の上限（秒）
    let Request: [method@String, url@String, headers@Dict<String, String>, content@String, seconds@Double] {
        let header@String -> String -> Self -> Self: { name, value, self | ($method, $url, (name, value) ~ $headers$put, $content, $seconds) ~ Self }
        let body@String -> Self -> Self: { text, self | ($method, $url, $headers, text, $seconds) ~ Self }
        // JSON の本文と、その Content-Type を付ける
        let jsonBody@Dyn -> Self -> Self: { v, self | ($method, $url, ("Content-Type", "application/json; charset=utf-8") ~ $headers$put, v ~ Json.write, $seconds) ~ Self }
        let timeout@Double -> Self -> Self: { s, self | ($method, $url, $headers, $content, s) ~ Self }
    }

    let request@String -> String -> Request: { method, url | (method, url, unit ~ Dict.empty, "", 30.0) ~ Request }

    let send@Request -> Result<Response>: { q |
        let limit: q$seconds * 1000 ~ round ~ toLong ~ java.time.Duration.ofMillis
        let b@java.net.http.HttpRequest.Builder: (q$url ~ java.net.URI.create) ~ java.net.http.HttpRequest.newBuilder<java.net.URI>
        limit ~ b$timeout
        q$headers$each { k, v | (k, v) ~ b$header; unit }
        (q$method, q$content = "" ~ if { unit ~ java.net.http.HttpRequest.BodyPublishers.noBody } { q$content ~ java.net.http.HttpRequest.BodyPublishers.ofString<String> }) ~ b$method
        let r: ((b$build, unit ~ java.net.http.HttpResponse.BodyHandlers.ofString<>) ~ client$send)$get
        let hs: r$headers$map$entrySet ~ collect
        let headers: (hs$map { h | (h$getKey ~ str)$toLowerCase<> } ~ collect, hs$map { h | ", " ~ (h$getValue ~ collect)$join } ~ collect) ~ Dict.zip
        (r$statusCode, headers, r$body, r$uri ~ str) ~ Response
    }

    // 転送（301 など）には従う
    let client@java.net.http.HttpClient: {
        let b@java.net.http.HttpClient.Builder: unit ~ java.net.http.HttpClient.newBuilder
        java.net.http.HttpClient.Redirect.NORMAL ~ b$followRedirects
        10L ~ java.time.Duration.ofSeconds<Long> ~ b$connectTimeout
        b$build
    } ~ { f | unit ~ f }

    let get@String -> Result<Response>: { url | ("GET", url) ~ request ~ send }
    let delete@String -> Result<Response>: { url | ("DELETE", url) ~ request ~ send }
    let post@String -> String -> Result<Response>: { url, text | text ~ (("POST", url) ~ request)$body ~ send }
    let postJson@String -> Dyn -> Result<Response>: { url, v | v ~ (("POST", url) ~ request)$jsonBody ~ send }
    let putJson@String -> Dyn -> Result<Response>: { url, v | v ~ (("PUT", url) ~ request)$jsonBody ~ send }

    // クエリーを付ける: (url, #("q": "ケーキ")) ~ Http.withQuery
    let withQuery@String -> Dict<String, Dyn> -> String: { url, q |
        q$isEmpty ~ if { url } {
            url + ("?" ~ url$contains ~ if { "&" } { "?" }) + ("&" ~ (q$map { k, v | (k ~ escape) + "=" + ((v ~ str) ~ escape) })$join)
        }
    }
    let escape@String -> String: { s | (s, java.nio.charset.StandardCharsets.UTF_8) ~ java.net.URLEncoder.encode<String, java.nio.charset.Charset> }
}
