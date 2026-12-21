# ديوني (Doyouni)

تطبيق أندرويد أصلي ونسخة ويب لتسجيل الديون: مين ليه فلوس عندك ومين عليه، مع تذكيرات بمواعيد السداد، وسجل لكل دفعة، وشبح بيحسبلك خطة سداد بأرقامك.

[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/platform-Android%208%2B%20%7C%20Web-lightgrey)
![Language](https://img.shields.io/badge/language-Kotlin%20%7C%20HTML-7f52ff)

<p align="center">
  <img src="screenshots/app-home.png" width="300" alt="الرئيسية">
  <img src="screenshots/app-chat.png" width="300" alt="شاشة الشبح">
</p>

## التحميل

- صفحة التحميل: **https://doyouni-ghost.tom-salawat.workers.dev/download**
- آخر إصدار (APK مباشر): **https://github.com/Tomdev920/doyouni/releases/latest**
- التطبيق على الويب: **https://doyouni-ghost.tom-salawat.workers.dev/**

الـAPK بيتنزّل ويتثبّت يدوي (مش من Google Play)، فالأندرويد هيطلب منك تسمح بالتثبيت من مصدر غير معروف مرة واحدة.

## المميزات

- سجّل دين في ثانية: المبلغ، الناحية (عليّ / ليّ)، اسم الشخص، التاريخ، وموعد السداد.
- تصنيفات وأولوية، وقسم منفصل لديون المحل.
- تذكيرات لكل دين: قبل الميعاد، يوم السداد، وبعد التأخير.
- الشبح: بترد على أسئلتك عن فلوسك بالكلام العادي، وبتحسبلك خطة سداد بالأرقام.
- إدخال بالصوت في الشات.
- فاتورة لكل شخص: صورة الفاتورة جاهزة تبعتها على واتساب أو أي تطبيق تاني فيها كل تفاصيله والمتبقي.
- نسخة احتياطية واسترجاع بملف JSON.
- مزامنة اختيارية بحساب (إيميل وباسورد) بين الموبايل والويب.
- عربي بالكامل، RTL، وبدون إعلانات.

## أوفلاين

كل حاجة أساسية بتشتغل بدون نت: تسجيل الديون، السداد، التذكيرات، الفاتورة، والنسخ الاحتياطي. البيانات بتتخزن على الجهاز.

اللي محتاج نت بس: كلام الشبح مع الموديل، والمزامنة لو ربطت حساب. لو النت قطع، الباقي بيفضل شغال عادي.

## البناء

مفيش Gradle هنا: `aapt2` + `kotlinc` + `d8` + `apksigner` على طول.

```bash
ANDROID_SDK=~/sdk/android KOTLIN_HOME=~/sdk/kotlinc \
KEYSTORE=~/keys/doyouni.jks KS_PASS_FILE=~/keys/ks-pass.txt \
VERSION_CODE=88 VERSION_NAME=8.8 ./build.sh
```

الإصدارات المطلوبة بالظبط، والمتغيرات، وبوابات البناء اللي بتمنع APK فاضي، ومفتاح التوقيع — كله في [`BUILDING.md`](BUILDING.md).

## هيكل المشروع

```
app/src/main/java/app/doyouni/   MainActivity, Ui, Domain, Reminders, Chat, Invoice, Sync
app/src/main/res/                الأيقونات والألوان والستايلات
app/src/main/assets/             الخطوط وفيديوهات الشبح
web/index.html                   التطبيق على الويب (الملف اللي شغال لايف)
web/download.html                صفحة التحميل
web/deploy/                      جدول المسارات وسكريبت النشر
icons/                           أيقونة التطبيق بكل مقاساتها
docs/                            التصميم والتوكنات ومراجع الفاتورة
build.sh / pack.sh               بناء وتوقيع الـAPK
```

## الرخصة

[MIT](LICENSE) — تامر محمد (Tamer Mohamed)

---

# Doyouni (English)

A native Android app and a web build for tracking debts: who owes you money and who you owe, with due-date reminders, a full payment history, and a ghost that works out a repayment plan from your own numbers.

<p align="center">
  <img src="screenshots/app-home.png" width="300" alt="Home">
  <img src="screenshots/app-chat.png" width="300" alt="Chat">
</p>

## Download

- Download page: **https://doyouni-ghost.tom-salawat.workers.dev/download**
- Latest release (direct APK): **https://github.com/Tomdev920/doyouni/releases/latest**
- Web app: **https://doyouni-ghost.tom-salawat.workers.dev/**

The APK is installed manually (it is not on Google Play), so Android asks once for permission to install from an unknown source.

## What it does

- Record a debt in seconds: amount, direction (I owe / owed to me), person, date, due date.
- Categories and priority, plus a separate section for shop debts.
- Per-debt reminders: before the due date, on it, and after it is late.
- The ghost: answers questions about your money in plain Arabic and turns them into a numbered repayment plan.
- Voice input in the chat.
- A per-person invoice image you can send on WhatsApp with that person's full history, direction and remaining balance.
- JSON backup and restore.
- Optional account sync between phone and web.
- Fully Arabic, RTL, no ads.

## Offline

Everything essential works with no connection: recording debts, payments, reminders, the invoice image and backups. Data lives on the device.

Only two things need a network: talking to the ghost (the model runs behind a proxy) and sync if you link an account. Pull the plug and the rest keeps working.

## Build

No Gradle: `aapt2` + `kotlinc` + `d8` + `apksigner`, straight through.

```bash
ANDROID_SDK=~/sdk/android KOTLIN_HOME=~/sdk/kotlinc \
KEYSTORE=~/keys/doyouni.jks KS_PASS_FILE=~/keys/ks-pass.txt \
VERSION_CODE=88 VERSION_NAME=8.8 ./build.sh
```

Exact tool versions, the environment variables, the gates that refuse an empty APK, and the signing keystore situation are all in [`BUILDING.md`](BUILDING.md).

## Layout

```
app/src/main/java/app/doyouni/   MainActivity, Ui, Domain, Reminders, Chat, Invoice, Sync
app/src/main/res/                icons, colours, styles
app/src/main/assets/             fonts and the ghost clips
web/index.html                   the web app (the file that is live)
web/download.html                the download page
web/deploy/                      route table and deploy script
icons/                           the app icon at every size
docs/                            design spec, tokens, invoice references
build.sh / pack.sh               build and sign the APK
```

## License

[MIT](LICENSE) — Tamer Mohamed
