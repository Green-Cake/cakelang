// time.cake: 日付、時刻、長さ
use `time`
let d: (2027, 1, 31) ~ Date
d + (3 ~ Period.days) ~ outln
d + (1 ~ Period.months) ~ outln
((2027, 12, 25) ~ Date) - d ~ outln
(((2027, 12, 25) ~ Date) - d)$dayCount + 1 ~ outln
d - (1 ~ Period.years) ~ outln
d < ((2027, 2, 1) ~ Date) ~ outln
d$weekday ~ outln
d$weekday$isWeekend ~ outln
"yyyy/MM/dd" ~ d$format ~ outln
("2027-02-30" ~ Date.parse) ? d ~ outln
(("2/3/2027", "d/M/yyyy") ~ Date.parseAs)$get ~ outln
(("30/2/2027", "d/M/yyyy") ~ Date.parseAs) ? d ~ outln
((2027, 2, 30) ~ Date.of) ? d ~ outln
((2027, 2, 2) ~ Date) ~ d$until ~ outln
((2030, 1, 30) ~ Date) ~ d$monthsUntil ~ outln
let t: (9, 30) ~ d$at
t ~ outln
t + (90 ~ Duration.minutes) ~ outln
t + (1 ~ Period.months) - (0.5 ~ Duration.seconds) ~ outln
(t + (1 ~ Period.days)) - t ~ outln
(2 ~ Duration.hours) + (30 ~ Duration.minutes) ~ outln
((1.25 ~ Duration.seconds) * 2)$inSeconds ~ outln
-(1.25 ~ Duration.seconds) ~ outln
(1 ~ Duration.hours) / (15 ~ Duration.minutes) ~ outln
(1 ~ Duration.hours) / 4 ~ outln
(t$epochMillis ~ DateTime.ofEpochMillis) = t ~ outln
"2027-01-31T09:30" ~ DateTime.parse ~ outln
(14 ~ Period.months) + (3 ~ Period.days) ~ outln
(2 ~ Period.weeks) * 3 ~ outln
#((2027, 3, 1) ~ Date, d)$sort ~ outln
d ~ match { Date[y, 1, _] => y; _ => 0 } ~ outln
({ 1 } ~ Duration.measure)$nanos >= 0L ~ outln
(unit ~ Date.today) > d || true ~ outln
(1 ~ Period.days) = (1 ~ Period.days) ~ outln
