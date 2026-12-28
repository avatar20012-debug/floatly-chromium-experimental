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

### Experimental Chromium work

The private `chromium-integration` branch is being prepared for a separate full Chromium browser APK with package ID `app.floatinginst.browser.experimental`. Its planned features include multi-tab browsing, Chrome extension support, a categorized Speed Dial start page, and an action to open the current Chromium tab in Floatly's existing floating WebView window. The stable app and its WebView services remain separate and intact. Extension compatibility will be tested incrementally on an Android phone; Muse is deferred until after simpler extensions.

The `app-experimental` Gradle module is only a WebView service-test harness (`app.floatinginst.browser.serviceharness`), not the Chromium browser and not an extension-capable APK.

### Build from source

- Android Studio/SDK: Android API 34; minimum Android version: Android 8.0 (API 26).
- JDK 17; the Gradle wrapper is included.
- App ID: `app.floatinginst.browser`.
- WebView service-test harness package: `app.floatinginst.browser.serviceharness` (`app-experimental` module).
- The separate Chromium APK target uses package ID `app.floatinginst.browser.experimental` and is built through the private staged Chromium workflow, not by the Gradle harness task.
- Current source version: `1.3.13` (version code `26`).

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app-experimental:assembleDebug :floatly-webview-services:assembleDebug
```

The stable debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`; the WebView service harness is generated at `app-experimental/build/outputs/apk/debug/app-experimental-debug.apk`; and the reusable services AAR is under `floatly-webview-services/build/outputs/aar/`. Private GitHub Actions validation builds these outputs and runs the unit tests. The full Chromium APK is a separate staged build.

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

### تجربة Chromium

يُجهَّز الفرع الخاص `chromium-integration` لإضافة APK منفصل بمتصفح Chromium كامل ومعرّف الحزمة `app.floatinginst.browser.experimental`. تشمل الخطة تبويبات متعددة، وتشغيل إضافات Chrome، وصفحة بداية Speed Dial بأقسام منظّمة، وإجراء يفتح تبويب Chromium الحالي في نافذة Floatly العائمة الحالية المبنية على WebView. النسخة الأساسية وخدماتها ستبقيان منفصلتين كما هما. اختبار توافق الإضافات هيكون تدريجيًا على هاتف Android؛ واختبار Muse مؤجّل لما بعد تجربة إضافات أبسط.

وحدة Gradle المسماة `app-experimental` هي مجرد حاوية لاختبار خدمات WebView (`app.floatinginst.browser.serviceharness`)، وليست متصفح Chromium ولا APK يدعم إضافات Chrome.

### البناء من المصدر

- Android SDK API 34؛ أقل إصدار مدعوم: Android 8.0 (API 26).
- JDK 17؛ يتضمن المشروع Gradle Wrapper.
- معرّف التطبيق: `app.floatinginst.browser`.
- معرّف حاوية اختبار خدمات WebView: `app.floatinginst.browser.serviceharness` (وحدة `app-experimental`).
- APK Chromium المنفصل سيستخدم `app.floatinginst.browser.experimental`، ويُبنى عبر مسار Chromium خاص ومتدرّج، وليس عبر مهمة Gradle الخاصة بحاوية الاختبار.
- إصدار المصدر الحالي: `1.3.13` (رقم الإصدار `26`).

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app-experimental:assembleDebug :floatly-webview-services:assembleDebug
```

ينتج APK النسخة الأساسية في `app/build/outputs/apk/debug/app-debug.apk`، وحاوية اختبار خدمات WebView في `app-experimental/build/outputs/apk/debug/app-experimental-debug.apk`، وملف AAR للخدمات داخل `floatly-webview-services/build/outputs/aar/`. يشغّل GitHub Actions الخاص الاختبارات ويبني هذه المخرجات. أما APK Chromium الكامل فله بناء منفصل ومتدرّج.

### الخصوصية

لا يحتاج التطبيق إلى حساب. تُحفظ الإعدادات والمفضلات وسجل التصفح والجلسات على الجهاز. لا يتضمن Floatly تحليلات أو خدمة خلفية.
