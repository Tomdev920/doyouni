# ديوني (Doyouni)

تطبيق مصري بسيط لتسجيل الديون: مين ليه فلوس عندك ومين عليه، مع تذكيرات بمواعيد السداد، وسجل لكل عملية سداد.

المشروع فيه نسختين من نفس التطبيق:

- **تطبيق أندرويد أصلي** مكتوب بـ Kotlin خالص من غير WebView ومن غير AndroidX، وبيشتغل من غير إذن إنترنت خالص. كل البيانات على الجهاز.
- **نسخة ويب** ملف HTML واحد شغالة من المتصفح.

## المميزات

- إضافة وتعديل وحذف الديون: المبلغ، الاتجاه (فلوس عليّ / فلوس ليّ)، رقم تليفون، ملاحظات، أولوية.
- قسم خاص لديون المحل بأيقونة وألوان مختلفة عن الديون الشخصية.
- تذكيرات مرنة لكل دين: قبل الميعاد بعدد أيام، يوم السداد، وتنبيه يومي بعد التأخير.
- أزرار اتصال وواتساب لكل دين ليه رقم.
- استيراد رقم التليفون من جهات الاتصال.
- نسخ احتياطي واسترجاع بصيغة JSON من خلال مدير الملفات.
- عربي بالكامل وRTL، بخط Cairo، ومن غير إيموجي (كل الأيقونات Vector).

## صور

| الرئيسية | قائمة الديون | السداد | الإعدادات |
|---|---|---|---|
| ![الرئيسية](screenshots/shot-home.png) | ![القائمة](screenshots/shot-list.png) | ![السداد](screenshots/shot-pay.png) | ![الإعدادات](screenshots/shot-settings.png) |

## الروابط

- نسخة الويب: https://tamer-doyouni.tom-salawat.workers.dev
- صفحة تحميل الـ APK: https://tamer-doyouni-get.tom-salawat.workers.dev

## البناء

الأندرويد بيتبني بسكريبت `build.sh` مباشرة (aapt2 + kotlinc + d8 + apksigner) من غير Gradle:

```bash
ANDROID_SDK=~/sdk/android KOTLIN_HOME=~/sdk/kotlinc \
KEYSTORE=~/my.keystore KS_PASS_FILE=~/ks-pass.txt \
VERSION_CODE=7 VERSION_NAME=2.4 ./build.sh
```

## هيكل المشروع

```
app/src/main/java/app/doyouni/   MainActivity, Ui, Domain, Reminders
app/src/main/res/                الأيقونات والألوان والستايلات
tools/                           سكريبتات توليد الأيقونات وتحديث الويب
web/index.html                   نسخة الويب الحية
build.sh                         بناء وتوقيع الـ APK
```

## الرخصة

MIT — تامر محمد (Tamer Mohamed)

---

# Doyouni (English)

A simple Egyptian Arabic debt tracker: who owes you money and who you owe, with due-date reminders and a full payment history.

Two builds of the same app:

- **Native Android app** written in pure Kotlin with no WebView, no AndroidX, and no internet permission. All data stays on the device.
- **Web app**: a single HTML file that runs in the browser.

## Features

- Add/edit/delete debts: amount, direction (owed to me / I owe), phone number, notes, priority.
- A dedicated shop-debts section with its own icon and colors.
- Flexible per-debt reminders: days before, on the due date, and daily after overdue.
- Call and WhatsApp buttons for any debt that has a phone number.
- Import a phone number from your contacts.
- JSON backup and restore through the system file picker.
- Fully Arabic and RTL, Cairo font, no emojis (all icons are vector drawables).

## Links

- Web app: https://tamer-doyouni.tom-salawat.workers.dev
- APK download page: https://tamer-doyouni-get.tom-salawat.workers.dev

## Build

The Android APK is built directly with `build.sh` (aapt2 + kotlinc + d8 + apksigner), no Gradle:

```bash
ANDROID_SDK=~/sdk/android KOTLIN_HOME=~/sdk/kotlinc \
KEYSTORE=~/my.keystore KS_PASS_FILE=~/ks-pass.txt \
VERSION_CODE=7 VERSION_NAME=2.4 ./build.sh
```

## License

MIT - Tamer Mohamed
