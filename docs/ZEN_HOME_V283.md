# خانهٔ ذن: یک کارت آمار، یک نوار مصرف، یک نبض ترافیک (V283)

شناسهٔ این فصل: `MARBLE_ZEN_HOME_V283`.

خواست کاربر روشن بود: طراحی صفحهٔ خانه برای یک کلاینت VPN/Proxy در تم تاریک، مینیمال و ذن؛ آمار دقیق
(`Ping`, `Jitter`, `Uptime`, `Exit IP`) در یک کارت شیشه‌ای واحد زیر دکمهٔ اتصال با جداکننده‌های ظریف و بدون
جعبه‌های جداگانه؛ نمودار ترافیک زندهٔ جمع‌وجور در پایین؛ آمار مصرف (`Down`, `Up`, `Session`, `Total`)
در یک ردیف منظم در پایین؛ بدون المان اضافه؛ و اعمال‌شده روی **هر سه سبک دکمهٔ اتصال** (`Dock Island`,
`Centre Morph`, `Hero Card`).

---

## ۱. قرارداد مدل (`model/ZenHome.kt`)

همهٔ تصمیم‌های چیدمان در یک آبجکت خالص Kotlin تعریف شده‌اند تا UI و تست‌ها از یک منبع بخوانند:

- `GRAPH_HEIGHT_DP = 56` (در برابر `104dp` قبلی).
- `statsOrder()` → `[PING, JITTER, UPTIME, EXIT]`.
- `usageOrder()` → `[DOWN, UP, SESSION, TOTAL]`.
- `dividerCount(n)` → `max(0, n - 1)` (برای ۴ خوانش، دقیقاً ۳ خط جداکنندهٔ `1.dp`).
- `stackFor(style)` → برای `DOCK_ISLAND` و `CENTER_MORPH`: `[STATS, GRAPH, USAGE]`؛ برای `HERO_CARD`: `[CONNECT, STATS, GRAPH, USAGE]`.
- `usageLabelKey(kind)` → کلیدهای موجود فرهنگ لغت (`Download`, `Upload`, `Session`, `Total`).

---

## ۲. پیاده‌سازی در سه سطح

1. **کارت آمار واحد (`MarbleHomeHero.kt`)**: `HeroMetricGrid` از شبکهٔ ۲×۲ با ۴ جعبهٔ جدا به یک کارت شیشه‌ای واحد (`RoundedCornerShape(MarbleRadius.CARD.dp)` با `surfaceContainerHigh` در `MarbleVeil.QUIET` و روکش `MarbleWash.FAINT`) تبدیل شد؛ `HeroMetricCell` پس‌زمینه، شکل و نشانگر اضافی را حذف کرد و بین ستون‌ها خط جداکنندهٔ عمودی `1.dp` قرار گرفت. `MarbleHeroPanel` پارامتر `showMetrics: Boolean = true` گرفت.
2. **هر سه سبک اتصال (`HomeScreen.kt`)**: در `HomeHeroStage`، برای `HERO_CARD` (`connectInPanel == true`)، `MarbleHeroPanel(..., showMetrics = false)` رسم می‌شود و بلافاصله زیر `MarbleConnectPill`، `HeroMetricGrid` نمایش داده می‌شود؛ در دو سبک داک (`DOCK_ISLAND` و `CENTER_MORPH`) کارت آمار داخل پنل باقی می‌ماند.
3. **نبض ترافیک و ردیف مصرف (`MarbleExpressiveShell.kt`, `HomeScreen.kt`)**: `MarbleTrafficSparkline` پارامتر `zen: Boolean = false` گرفت که در حالت `zen = true` لنز، برچسب اوج و راهنماهای اضافه را پنهان می‌کند، تعامل لمسی را غیرفعال می‌کند و موج آرام‌تری در حالت بیکار رسم می‌کند. `HomeTelemetryCard` با ارتفاع `ZenHome.GRAPH_HEIGHT_DP.dp` و یک ردیف ۴تایی `HomeReading` با جداکننده‌های عمودی `1.dp` بدون کاشی یا گلیف اضافه بازنویسی شد.

---

## ۳. راستی‌آزمایی

- `app/src/test/java/com/marbleng/app/model/ZenHomeV283Test.kt`: تست‌های واحد JVM برای قرارداد `ZenHome`.
- `app/src/test/java/com/marbleng/app/ui/ZenHomeV283UiTest.kt`: تست‌های Robolectric Compose برای کارت آمار واحد، جابه‌جایی کارت زیر پیل در `HERO_CARD`، حفظ کارت در سبک‌های داک، و حالت `zen = true` نمودار.
- `tools/design-system-conformance.py` و `scripts/system-integrity-check.py`.
