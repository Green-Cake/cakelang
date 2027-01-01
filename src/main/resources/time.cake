// 日付と時刻
//
//   use `time`
//   let d: (2027, 1, 31) ~ Date              2027-01-31
//   d + (3 ~ Period.days)                    2027-02-03
//   d + (1 ~ Period.months)                  2027-02-28（ない日は、その月の最後の日）
//   ((2027, 12, 25) ~ Date) - d              328d
//   (9, 30) ~ d$at                           2027-01-31T09:30
//   (2 ~ Duration.hours) + (30 ~ Duration.minutes)     2:30:00
//
//   Period   … 暦の上の間（月と日）。Date と DateTime に足せる
//   Duration … 時計で計る長さ。DateTime に足せる
// 時差は扱わない。今の時刻は、このコンピューターの設定のもの。

namespace Times {
    // ない日付（2 月 30 日など）を、近い日に直さずにエラーにする読み方
    let strict@String -> java.time.format.DateTimeFormatter: { p |
        java.time.format.ResolverStyle.STRICT ~ (("y", "u") ~ p$replaceAll ~ java.time.format.DateTimeFormatter.ofPattern<String>)$withResolverStyle
    }
}

// 時計で計る長さ。中は 10 億分の 1 秒の数
let Duration: [nanos@Long] {
    let seconds@java.lang.Number -> Self: { n | (n, 1000000000.0) ~ of }
    let millis@java.lang.Number -> Self: { n | (n, 1000000.0) ~ of }
    let minutes@java.lang.Number -> Self: { n | (n, 60000000000.0) ~ of }
    let hours@java.lang.Number -> Self: { n | (n, 3600000000000.0) ~ of }
    let of@java.lang.Number -> Double -> Self: { n, unit1 | (n$doubleValue * unit1) ~ java.lang.Math.round<Double> ~ Self }
    // ブロックの実行にかかった長さ
    let measure: { inline block |
        let from@Long: unit ~ java.lang.System.nanoTime
        unit ~ block
        ((unit ~ java.lang.System.nanoTime) - from) ~ Self
    }

    let inMillis@Self -> Double: { self | $nanos / 1000000.0 }
    let inSeconds@Self -> Double: { self | $nanos / 1000000000.0 }
    let inMinutes@Self -> Double: { self | $nanos / 60000000000.0 }
    let inHours@Self -> Double: { self | $nanos / 3600000000000.0 }

    @Add { impl let add: { o, self | ($nanos + o$nanos) ~ Self } }
    @Sub { impl let sub: { o, self | ($nanos - o$nanos) ~ Self } }
    @Neg { impl let neg: { self | (0L - $nanos) ~ Self } }
    @Scale { impl let scale: { k, self | ($nanos * k) ~ java.lang.Math.round<Double> ~ Self } }
    // 何倍か
    @Div<Self, Double> { impl let div: { o, self | $nanos / (o$nanos * 1.0) } }
    @Ord { impl let compare: { o, self | ($nanos, o$nanos) ~ java.lang.Long.compare } }
    // 時:分:秒
    @Show { impl let show: { self |
        let n: $nanos ~ java.lang.Math.abs<Long>
        let s: n / 1000000000L
        let two@Long -> String: { x | (x < 10L ~ if { "0" } { "" }) + x }
        let rest: n % 1000000000L
        let tail: rest = 0L ~ if { "" } { "." + (("0+$", "") ~ (("" + (1000000000L + rest)) ~ { t | 1 ~ t$substring<Int> })$replaceFirst) }
        ($nanos < 0L ~ if { "-" } { "" }) + s / 3600L + ":" + ((s / 60L) % 60L ~ two) + ":" + (s % 60L ~ two) + tail
    } }
}

// 暦の上の間。1 か月の日数は月によって違うので、月と日を別に持つ
let Period: [monthCount@Int, dayCount@Int] {
    let days@Int -> Self: { n | (0, n) ~ Self }
    let weeks@Int -> Self: { n | (0, n * 7) ~ Self }
    let months@Int -> Self: { n | (n, 0) ~ Self }
    let years@Int -> Self: { n | (n * 12, 0) ~ Self }

    @Add { impl let add: { o, self | ($monthCount + o$monthCount, $dayCount + o$dayCount) ~ Self } }
    @Sub { impl let sub: { o, self | ($monthCount - o$monthCount, $dayCount - o$dayCount) ~ Self } }
    @Neg { impl let neg: { self | (0 - $monthCount, 0 - $dayCount) ~ Self } }
    @Mul<Int, Self> { impl let mul: { k, self | ($monthCount * k, $dayCount * k) ~ Self } }
    // 1y 2m 3d
    @Show { impl let show: { self |
        let ps: #(#($monthCount / 12, "y"), #($monthCount % 12, "m"), #($dayCount, "d"))$filter { p | p#0 != 0 } ~ collect
        ps$isEmpty ~ if { "0d" } { " " ~ (ps$map { p | "" + (p#0) + (p#1) })$join }
    } }
}

let Weekday: enum {
    Mon; Tue; Wed; Thu; Fri; Sat; Sun
    let isWeekend@Self -> Bool: { self | self ~ match { Sat => true; Sun => true; _ => false } }
}

// ない日付（2027, 2, 30）は、使ったときにエラーになる。先に調べるときは Date.of
let Date: [year@Int, month@Int, day@Int] {
    let of@Int -> Int -> Int -> Result<Self>: { y, m, d | ((y, m, d) ~ Self)$java ~ ofJava }
    let today@Unit -> Self: { _ | (unit ~ java.time.LocalDate.now<>) ~ ofJava }
    // 2027-01-31 の形を読む
    let parse@String -> Result<Self>: { s | s ~ java.time.LocalDate.parse<java.lang.CharSequence> ~ ofJava }
    // 形を決めて読む: ("31/1/2027", "d/M/yyyy") ~ Date.parseAs
    let parseAs@String -> String -> Result<Self>: { s, p | (s, p ~ Times.strict) ~ java.time.LocalDate.parse<java.lang.CharSequence, java.time.format.DateTimeFormatter> ~ ofJava }

    let java@Self -> java.time.LocalDate: { self | ($year, $month, $day) ~ java.time.LocalDate.of<Int, Int, Int> }
    let ofJava@java.time.LocalDate -> Self: { d | (d$getYear, d$getMonthValue, d$getDayOfMonth) ~ Self }

    let weekday@Self -> Weekday: { self | #(Weekday.Mon, Weekday.Tue, Weekday.Wed, Weekday.Thu, Weekday.Fri, Weekday.Sat, Weekday.Sun)#($java$getDayOfWeek$getValue - 1) }
    // 1 月 1 日が 1
    let dayOfYear@Self -> Int: { self | $java$getDayOfYear }
    let daysInMonth@Self -> Int: { self | $java$lengthOfMonth }
    let isLeapYear@Self -> Bool: { self | $java$isLeapYear }
    // 形を決めて書く: "yyyy年M月d日(E)" ~ d$format
    let format@String -> Self -> String: { p, self | (p ~ java.time.format.DateTimeFormatter.ofPattern<String>) ~ $java$format }
    // self から to の前の日まで
    let until@Self -> Self -> Seq<Self>: { to, self |
        let from: $java
        (0..<(to - self)$dayCount)$map { i | (i ~ toLong) ~ from$plusDays ~ ofJava } ~ collect
    }
    // to までの、満ちた月の数（年齢なら 12 で割る）
    let monthsUntil@Self -> Self -> Int: { to, self | ($java, to$java) ~ java.time.Period.between ~ { p | p$toTotalMonths ~ toInt } }

    @Add<Period, Self> { impl let add: { p, self | (p$dayCount ~ toLong) ~ ((p$monthCount ~ toLong) ~ $java$plusMonths)$plusDays ~ ofJava } }
    @Sub<Period, Self> { impl let sub: { p, self | self + -p } }
    // 何日後か（日だけで表す）
    @Sub<Self, Period> { impl let sub: { o, self | ($java$toEpochDay - o$java$toEpochDay) ~ toInt ~ Period.days } }
    @Ord { impl let compare: { o, self | o$java ~ $java$compareTo<java.time.chrono.ChronoLocalDate> } }
    @Show { impl let show: { self | $java ~ str } }
}

let DateTime: [date@Date, hour@Int, minute@Int, second@Double] {
    let now@Unit -> Self: { _ | (unit ~ java.time.LocalDateTime.now<>) ~ ofJava }
    // 2027-01-31T09:30 か 2027-01-31T09:30:15 の形を読む
    let parse@String -> Result<Self>: { s | s ~ java.time.LocalDateTime.parse<java.lang.CharSequence> ~ ofJava }
    let parseAs@String -> String -> Result<Self>: { s, p | (s, p ~ Times.strict) ~ java.time.LocalDateTime.parse<java.lang.CharSequence, java.time.format.DateTimeFormatter> ~ ofJava }
    // 1970 年 1 月 1 日 0 時（UTC）からのミリ秒
    let ofEpochMillis@Long -> Self: { ms | (ms ~ java.time.Instant.ofEpochMilli, unit ~ java.time.ZoneId.systemDefault) ~ java.time.LocalDateTime.ofInstant ~ ofJava }
    let epochMillis@Self -> Long: { self | ((unit ~ java.time.ZoneId.systemDefault) ~ $java$atZone)$toInstant$toEpochMilli }

    let java@Self -> java.time.LocalDateTime: { self |
        let n: ($second * 1000000000.0) ~ java.lang.Math.round<Double>
        ($date$java, ($hour, $minute, (n / 1000000000L) ~ toInt, (n % 1000000000L) ~ toInt) ~ java.time.LocalTime.of<Int, Int, Int, Int>) ~ java.time.LocalDateTime.of<java.time.LocalDate, java.time.LocalTime>
    }
    let ofJava@java.time.LocalDateTime -> Self: { t | (t$toLocalDate ~ Date.ofJava, t$getHour, t$getMinute, t$getSecond + t$getNano / 1000000000.0) ~ Self }

    let format@String -> Self -> String: { p, self | (p ~ java.time.format.DateTimeFormatter.ofPattern<String>) ~ $java$format }

    @Add<Duration, Self> { impl let add: { d, self | d$nanos ~ $java$plusNanos ~ ofJava } }
    @Add<Period, Self> { impl let add: { p, self | ($date + p, $hour, $minute, $second) ~ Self } }
    @Sub<Duration, Self> { impl let sub: { d, self | self + -d } }
    @Sub<Period, Self> { impl let sub: { p, self | self + -p } }
    @Sub<Self, Duration> { impl let sub: { o, self | (o$java, $java) ~ java.time.Duration.between ~ { d | d$toNanos ~ Duration } } }
    @Ord { impl let compare: { o, self | o$java ~ $java$compareTo<java.time.chrono.ChronoLocalDateTime> } }
    @Show { impl let show: { self | $java ~ str } }
}

namespace Date {
    // その日の時刻: (9, 30) ~ d$at
    let at@Int -> Int -> Date -> DateTime: { h, m, self | (self, h, m, 0.0) ~ DateTime }
}
