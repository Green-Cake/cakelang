#!/bin/sh
# 配布する zip を展開し、cake コマンドが動くかを確かめる。
#   sh .github/check-dist.sh cake-版.zip 版
# cake はエラーでも終了コードが 0 なので、出力を比べる。端末でのキー操作は確かめない。
set -eu
zip=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
version=$2

same() { # 名前 期待する出力 実際の出力
    if [ "$2" = "$3" ]; then echo "OK  $1"; else
        printf 'NG  %s\n--- 期待\n%s\n--- 実際\n%s\n' "$1" "$2" "$3"
        exit 1
    fi
}

work=$(mktemp -d)
mkdir "$work/使う 場所"
cd "$work/使う 場所"
unzip -q "$zip"
test -x "cake-$version/bin/cake"
ln -s "cake-$version/bin/cake" cake
hello=cake-$version/examples/hello.cake

got=$(./cake --version)
same "版" "Cake $version" "${got%%（*}"
expected=$(./cake itr "$hello")
case $expected in "Hello, Cake!"*) echo "OK  itr" ;; *) same "itr" "Hello, Cake!" "$expected" ;; esac
same "run" "$expected" "$(./cake "$hello")"
same "check" "$expected" "$(./cake check "$hello")"
./cake jar "$hello" hello.jar
same "jar" "$expected" "$(java -jar hello.jar)"

printf '"日本語" ~ outln\n' > 名前.cake
same "日本語の名前のファイル" "日本語" "$(./cake 名前.cake)"

cat > input.txt <<'IN'
let xs: #(3, 1, 2)
xs$sort
:type xs$sort
let f: { n@Int |
    n + 1
}
3 ~ f
"日本語"
"a" * 2
xs
:quit
never
IN
same "対話モード" '[1, 2, 3]
Seq<Int>
4
日本語
エラー: 入力7:1:1: 型エラー: * に使えない型です: String と Int
[3, 1, 2]' "$(./cake < input.txt)"
