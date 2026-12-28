# Floatly — متصفح ويب عائم للأندرويد

**Android floating web browser for multitasking · متصفح ويب عائم لتعدد المهام**

[English](#english) | [العربية](#العربية)

Floatly متصفح Android يفتح صفحات الويب في نوافذ عائمة قابلة للتحريك وتغيير الحجم، لتواصل التصفح أثناء استخدام تطبيقات أخرى.

## English

Floatly is an Android web browser that opens pages in movable, resizable floating windows, so you can browse while using other apps.

### Features

- Movable and resizable floating browser windows; minimize and restore them, with multiple windows and tabs.
- Drag and drop files from other Android apps onto webpages open in a Floatly window.
- Browser navigation, desktop view, and support for opening web links and searches; Floatly can be selected as the default browser.
- Quick links, bookmarks, browsing history, and saved-session restore.
- In-app download manager with download confirmation, progress, open, share, and retry actions.
- Optional ad blocking and popup controls.
- Arabic and English interface, including RTL layout, with light, dark, and system theme options.

### Build from source

- Android Studio/SDK: Android API 34; minimum Android version: Android 8.0 (API 26).
- JDK 17; the Gradle wrapper is included.
- App ID: `app.floatinginst.browser`.
- Side-by-side experimental package: `app.floatinginst.browser.experimental` (`app-experimental` module). It currently reuses the WebView engine and does not run Chrome extensions yet.
- Current source version: `1.3.13` (version code `26`).

```bash
./gradlew testDebugUnitTest assembleDebug
```

The stable debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`; the separate experimental package is generated under `app-experimental/build/outputs/apk/debug/`. GitHub Actions runs the unit tests and builds both APKs for pushes and pull requests.

### Privacy

No account is required. App settings, bookmarks, history, and saved sessions are stored on the device. Floatly has no analytics or backend service.

## العربية

Floatly متصفح ويب لنظام Android يعرض الصفحات في نوافذ عائمة قابلة للتحريك وتغيير الحجم، لتتمكن من التصفح أثناء استخدام تطبيقات أخرى.

### المميزات

- نوافذ متصفح عائمة قابلة للتحريك وتغيير الحجم، مع إمكانية تصغيرها واستعادتها، واستخدام عدة نوافذ وتبويبات.
- سحب الملفات من تطبيقات Android الأخرى وإفلاتها على صفحات الويب المفتوحة داخل نافذة Floatly.
- أدوات التنقل ووضع سطح المكتب، وفتح روابط الويب وعمليات البحث؛ ويمكن اختيار Floatly متصفحًا افتراضيًا.
- روابط سريعة ومفضلات وسجل تصفح واستعادة الجلسة المحفوظة.
- مدير تنزيلات داخل التطبيق يتضمن تأكيد التنزيل ومتابعة تقدمه وفتحه ومشاركته وإعادة المحاولة.
- خيارات اختيارية لحجب الإعلانات والتحكم بالنوافذ المنبثقة.
- واجهة بالعربية والإنجليزية مع دعم RTL، وخيارات للمظهر الفاتح والداكن ومظهر النظام.

### البناء من المصدر

- Android SDK API 34؛ أقل إصدار مدعوم: Android 8.0 (API 26).
- JDK 17؛ يتضمن المشروع Gradle Wrapper.
- معرّف التطبيق: `app.floatinginst.browser`.
- معرّف النسخة التجريبية القابلة للتثبيت بجوار النسخة الأساسية: `app.floatinginst.browser.experimental` (وحدة `app-experimental`). تستخدم حاليًا محرك WebView نفسه ولا تشغّل إضافات Chrome بعد.
- إصدار المصدر الحالي: `1.3.13` (رقم الإصدار `26`).

```bash
./gradlew testDebugUnitTest assembleDebug
```

ينتج ملف النسخة الأساسية في `app/build/outputs/apk/debug/app-debug.apk`، وملف النسخة التجريبية في `app-experimental/build/outputs/apk/debug/`. يشغّل GitHub Actions اختبارات الوحدة ويبني النسختين عند الدفع إلى المستودع أو فتح طلب دمج.

### الخصوصية

لا يحتاج التطبيق إلى حساب. تُحفظ الإعدادات والمفضلات وسجل التصفح والجلسات على الجهاز. لا يتضمن Floatly تحليلات أو خدمة خلفية.
