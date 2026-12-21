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

- التطبيق (الويب): https://doyouni-ghost.tom-salawat.workers.dev/
- صفحة التحميل: https://doyouni-ghost.tom-salawat.workers.dev/download

## مفتاح التوقيع

مفتاح التوقيع (`keystore`) **مش في الريبو، ومينفعش يتحط فيه أبداً**. هو اللي بيخلي أي نسخة جديدة تتنزل فوق اللي قبلها، وأي حد معاه يقدر ينشر تطبيق باسم صاحب المشروع.

البناء بياخده من متغيرات البيئة: `KEYSTORE` و`KS_PASS_FILE` و`KEY_ALIAS`، زي ما هو مكتوب في `build.sh`. اتنسخه في مكان آمن بره الريبو (نسختين على الأقل، واحدة منهم أوفلاين)، ومايتحطش في أي خدمة مشاركة.

## البناء

الأندرويد بيتبني بسكريبت `build.sh` مباشرة (aapt2 + kotlinc + d8 + apksigner) من غير Gradle. كل التفاصيل — الإصدارات المطلوبة، والمتغيرات، ومفتاح التوقيع، والبوابات اللي بتمنع بناءً فاضي — في [`BUILDING.md`](BUILDING.md):

```bash
ANDROID_SDK=~/sdk/android KOTLIN_HOME=~/sdk/kotlinc \
KEYSTORE=~/my.keystore KS_PASS_FILE=~/ks-pass.txt \
VERSION_CODE=7 VERSION_NAME=2.4 ./build.sh
```

## هيكل المشروع

```
app/src/main/java/app/doyouni/   MainActivity, Ui, Domain, Reminders, Chat
app/src/main/res/                الأيقونات والألوان والستايلات
app/src/main/assets/             الخطوط (Alexandria, Cairo) وفيديوهات الشبح
tools/                           سكريبتات توليد الأيقونات وتحديث الويب
web/index.html                   التطبيق على الويب (الملف اللي شغال لايف)
web/download.html                صفحة التحميل (الـQR والأيقونات وزرار التحميل)
web/media/                       فيديوهات الشبح اللي بيستخدمها الويب
web/deploy/                      جدول المسارات وسكريبت النشر على Cloudflare
icons/                           أيقونة التطبيق بكل مقاساتها + كارت الشير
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

- Web app: https://doyouni-ghost.tom-salawat.workers.dev/
- Download page: https://doyouni-ghost.tom-salawat.workers.dev/download

## The signing keystore

The signing keystore is **not in this repo and must never be**. It is what makes each new build install over the previous one, and anyone holding it can publish an app under the owner's name.

The build reads it from environment variables — `KEYSTORE`, `KS_PASS_FILE`, `KEY_ALIAS` — exactly as `build.sh` shows. Keep a copy somewhere safe outside the repo, at least two of them, one offline. Never put it in a shared service.

## Build

The Android APK is built directly with `build.sh` (aapt2 + kotlinc + d8 + apksigner), no Gradle. Every detail — required versions, environment variables, the signing keystore, and the gates that refuse an empty build — is in [`BUILDING.md`](BUILDING.md):

```bash
ANDROID_SDK=~/sdk/android KOTLIN_HOME=~/sdk/kotlinc \
KEYSTORE=~/my.keystore KS_PASS_FILE=~/ks-pass.txt \
VERSION_CODE=7 VERSION_NAME=2.4 ./build.sh
```

## Project layout

```
app/src/main/java/app/doyouni/   MainActivity, Ui, Domain, Reminders, Chat
app/src/main/res/                icons, colours, styles
app/src/main/assets/             fonts (Alexandria, Cairo) and the ghost clips
tools/                           icon generation and web patching scripts
web/index.html                   the web app (the file that is live)
web/download.html                the download page (QR, icons, download button)
web/media/                       ghost clips used by the web build
web/deploy/                      route table and Cloudflare deploy script
icons/                           the app icon at every size, plus the share card
build.sh                         build and sign the APK
```

## License

MIT - Tamer Mohamed
