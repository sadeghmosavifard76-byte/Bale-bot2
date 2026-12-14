# چرم‌یار بله (CharmYar Bale)

اپلیکیشن اندرویدی مدیریت هوشمند فروشگاه چرم طبیعی و ربات پیام‌رسان **بله**، ساخته‌شده با **Kotlin**، **Jetpack Compose (Material 3)**، **Room (Offline-First)**، **Firebase** و **Firebase AI Logic**.

---

## ویژگی‌های کلیدی

- **تم «آتلیه چرم» (Dark / Light) با RTL کامل**: فونت‌های محلی `Vazirmatn` و `JetBrains Mono`، پشتیبانی از مقیاس فونت بزرگ و طراحی واکنش‌گرا برای گوشی (`NavigationBar`) و تبلت (`NavigationRail`).
- **ناوبری ۵ تبه**: داشبورد، کاتالوگ محصولات چرم طبیعی، پیام‌رسانی (صندوق CRM، ۶ پوشه، Lead Score از ۵ تا ۱۰۰ و ارسال انبوه)، هوشمندسازی و محتوا (مشاور AI، آموزش مدیر، ۲۰۰ پاسخ تخصصی، پاسخ آماده و شبیه‌ساز، قالب‌های پیام، استودیو محتوا و پوسترساز Canvas)، و مالی و تنظیمات (۸ روش پرداخت، چرخه سفارش و بکاپ/بازیابی JSON بدون مجوز حافظه).
- **معماری Offline-First با Room**: ۹ جدول مستقل (`bot_messages`، `saved_chats`، `auto_reply_rules`، `leather_products`، `payment_links`، `broadcast_logs`، `message_templates`، `ai_knowledge`، `content_drafts`) همراه با ایندکس، `exportSchema = true` و `Migration` صریح.
- **سرویس پس‌زمینه سازگار با Android 14 و 15**: استفاده از `ForegroundService` با نوع `dataSync`، مدیریت `onTimeout` در Android 15 و ادامه کار با `WorkManager`.

---

## امنیت، حریم خصوصی و مجوزها

اپلیکیشن دقیقاً فقط ۶ مجوز زیر را در `AndroidManifest.xml` دارد و **هیچ مجوز دسترسی به حافظه** (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_*`) درخواست نمی‌کند (انتخاب عکس با Android Photo Picker و بکاپ/خروجی با SAF و MediaStore انجام می‌شود):

1. `INTERNET`
2. `ACCESS_NETWORK_STATE`
3. `FOREGROUND_SERVICE`
4. `FOREGROUND_SERVICE_DATA_SYNC`
5. `POST_NOTIFICATIONS` (درخواست در زمان اجرا در Android 13+)
6. `RECORD_AUDIO` (درخواست در زمان اجرا فقط هنگام ضبط پیام صوتی)

سایر تمهیدات امنیتی پیاده‌سازی‌شده:
- **ذخیره‌سازی رمزنگاری‌شده**: توکن ربات بله، توکن پرداخت بله، شماره کارت بانکی و کلیدهای حساس فقط با **Android Keystore (AES-256-GCM)** ذخیره می‌شوند و هرگز در Room، DataStore، لاگ یا فایل بکاپ JSON قرار نمی‌گیرند.
- **ممانعت از بکاپ خودکار داده‌های حساس**: `android:allowBackup="false"` به همراه `data_extraction_rules.xml` (Android 12+) و `backup_rules.xml` برای مستثنا کردن دیتابیس، DataStore، فایل‌های رسانه و فایل رمزنگاری‌شده کلیدها.
- **ارتباط امن شبکه**: `network_security_config.xml` با `cleartextTrafficPermitted="false"` و ماسک‌کردن کامل توکن ربات بله در Interceptor شبکه.
- **R8 / ProGuard**: فعال در بیلد `release` همراه با حذف لاگ‌های `Log.v` / `Log.d` / `Log.i` و قوانین حفظ کلاس‌های Room، Retrofit/OkHttp، Firebase و WorkManager.

---

## ۱. راه‌اندازی Firebase

برای اجرای نسخه اختصاصی خود در Firebase مراحل زیر را در [Firebase Console](https://console.firebase.google.com/) انجام دهید:

### الف) اتصال اپلیکیشن و فایل پیکربندی
1. اپلیکیشن اندروید را با شناسه `com.aistudio.charmyarmgr.qvxkmp` (یا شناسه اختصاصی خود) در پروژه Firebase ثبت کنید.
2. اثر انگشت‌های **SHA-1** و **SHA-256** مربوط به:
   - کلید `debug`
   - کلید `upload keystore`
   - کلید **Play App Signing** (دریافتی از Google Play Console پس از ثبت اپ)
   را در بخش *Project Settings → Your Apps → Android* اضافه کنید.
3. فایل `google-services.json` را دانلود کرده و در مسیر `app/google-services.json` قرار دهید. *(توجه: برای مخازن عمومی، این فایل را در `.gitignore` نگه دارید.)*

### ب) Firebase Authentication (Google Sign-In)
1. در کنسول Firebase به بخش **Authentication → Sign-in method** بروید.
2. ارائه‌دهنده **Google** را فعال کنید.
3. اطمینان حاصل کنید `default_web_client_id` در فایل `google-services.json` تولید شده است تا ورود از طریق Jetpack `CredentialManager` کار کند.
4. اپلیکیشن بدون ورود به حساب گوگل نیز در حالت محلی (Room) به‌صورت کامل کار می‌کند و همگام‌سازی ابری اختیاری است.

### ج) Firebase App Check
1. در کنسول Firebase به بخش **App Check** بروید و اپلیکیشن اندروید را ثبت کنید:
   - برای نسخه **Release**: ارائه‌دهنده **Play Integrity** را فعال کنید (نیازمند ثبت SHA-256 کلید Play App Signing).
   - برای توسعه و تست **Debug**: از Debug Provider استفاده کرده و Debug Token چاپ‌شده در Logcat را در بخش *Manage debug tokens* ثبت کنید.
2. سرویس‌های **Cloud Firestore** و **Firebase AI Logic** را در App Check به حالت Enforce یا Monitor تنظیم کنید.

### د) قوانین امنیتی Firestore (`firestore.rules`)
قوانین صفر-اعتماد (Zero-Trust) در فایل `firestore.rules` قرار دارند و دسترسی هر کاربر را صرفاً به اسناد زیر مسیر `users/{uid}` خودش محدود می‌کنند. برای انتشار قوانین:

```bash
firebase login
firebase deploy --only firestore:rules
```

### هـ) Firebase AI Logic
1. در کنسول Firebase بخش **AI Logic (Gemini Developer API)** را فعال کنید.
2. نیازی به قرار دادن `GEMINI_API_KEY` در سورس کد نیست؛ درخواست‌های هوش مصنوعی از طریق SDK رسمی `Firebase.ai` و با محافظت App Check ارسال می‌شوند.
3. مدل پیش‌فرض و مدل جایگزین سریع در تنظیمات درون‌برنامه‌ای قابل تغییر هستند.

---

## ۲. ساخت بیلد Release و امضای دیجیتال

امضای نسخه Release در `app/build.gradle.kts` بدون هاردکد کردن رمز و از طریق متغیرهای محیطی (یا تنظیمات امن محیط ساخت محلی) خوانده می‌شود.

### الف) ساخت کلید Upload Keystore (فقط یک‌بار)
```bash
keytool -genkeypair -v -storetype PKCS12 \
  -keystore my-upload-key.jks \
  -alias upload \
  -keyalg RSA -keysize 2048 -validity 10000
```
*(نام مستعار `upload` باید دقیقاً با `keyAlias = "upload"` در `app/build.gradle.kts` یکسان باشد. هرگز فایل `.jks` یا `.keystore` و رمزهای آن را در Git کامیت نکنید؛ این فایل‌ها در `.gitignore` مسدود شده‌اند.)*

### ب) تنظیم متغیرهای محیطی و ساخت AAB / APK
```bash
export KEYSTORE_PATH="/absolute/path/to/my-upload-key.jks"
export STORE_PASSWORD="your-store-password"
export KEY_PASSWORD="your-key-password"

# ساخت Android App Bundle (پیشنهادی برای گوگل‌پلی)
./gradlew :app:bundleRelease

# یا ساخت APK نهایی
./gradlew :app:assembleRelease
```
خروجی نهایی در مسیرهای زیر ایجاد می‌شود:
- AAB: `app/build/outputs/bundle/release/app-release.aab`
- APK: `app/build/outputs/apk/release/app-release.apk`
- فایل نگاشت R8 برای بارگذاری در Play Console (جهت خوانش کرش‌ها): `app/build/outputs/mapping/release/mapping.txt`

---

## ۳. اجرای تست‌های واحد و بررسی کیفیت

```bash
# اجرای تمام تست‌های واحد (BaleBotService، AI، CRM، سفارش و پرداخت)
./gradlew :app:testDebugUnitTest

# اجرای Android Lint
./gradlew :app:lintDebug
```

---

## ۴. چک‌لیست انتشار در Google Play Console

پیش از انتشار در **Production** یا **Closed/Internal Testing**، موارد زیر را در Google Play Console تکمیل کنید:

### ۱) فرم Foreground Service (`FOREGROUND_SERVICE_DATA_SYNC`)
- **نوع سرویس**: `dataSync` (`BalePollingService`).
- **دلیل کاربردی برای بازبین گوگل**: «دریافت مداوم پیام‌های جدید مشتریان از ربات پیام‌رسان بله و ارسال پاسخ خودکار بر اساس کاتالوگ فروشگاه؛ تا زمانی که مدیر سرویس را فعال نگه دارد، نوتیفیکیشن دائمی با شمارنده پاسخ‌ها و دکمه توقف فوری نمایش داده می‌شود و در صورت رسیدن به سقف زمانی Android 15، سرویس متوقف شده و وضعیت با WorkManager مدیریت می‌شود.»
- **ویدئوی اثبات (اجباری)**: یک ویدئوی کوتاه ۲۰ تا ۴۰ ثانیه‌ای از گوشی ضبط کنید که روشن کردن سرویس در تنظیمات، ظاهر شدن نوتیفیکیشن دائمی در نوار اعلان و عملکرد دکمه **«توقف»** را نشان دهد.

### ۲) سیاست حریم خصوصی (Privacy Policy)
- لینک صفحه وب سیاست حریم خصوصی را در بخش *App content → Privacy policy* ثبت کنید.
- در متن سیاست حریم خصوصی شفاف توضیح دهید:
  - اطلاعات حساب گوگل (در صورت ورود اختیاری) صرفاً برای همگام‌سازی ابری داده‌های فروشگاه در Firestore استفاده می‌شود.
  - توکن ربات بله و اطلاعات کارت بانکی به‌صورت رمزنگاری‌شده روی دستگاه کاربر نگهداری می‌شوند و با اشخاص ثالث به اشتراک گذاشته نمی‌شوند.
  - دسترسی میکروفن (`RECORD_AUDIO`) صرفاً به درخواست مستقیم کاربر برای ضبط پیام صوتی جهت ارسال به مشتری بله استفاده می‌شود.
  - نحوه حذف حساب و پاک کردن داده‌ها (درون اپ و از طریق ایمیل پشتیبانی).

### ۳) فرم Data Safety
- **جمع‌آوری و انتقال داده**:
  - نام و ایمیل (اختیاری — فقط در صورت ورود با گوگل برای همگام‌سازی ابری).
  - محتوای پیام‌ها و رسانه‌ها (ارسال پیام/عکس/ویس به API پیام‌رسان بله و پردازش متن توسط Firebase AI Logic به درخواست کاربر).
- **امنیت انتقال**: تمام داده‌ها در حین انتقال با HTTPS/TLS رمزنگاری می‌شوند (`cleartextTrafficPermitted="false"`).
- **عدم فروش داده**: داده‌های کاربر به اشخاص ثالث فروخته نمی‌شود و برای تبلیغات هدفمند استفاده نمی‌شود.
- **حذف داده**: امکان خروج از حساب و حذف داده‌های محلی/ابری فراهم است.

### ۴) اعلام استفاده از هوش مصنوعی مولد (AI-Generated Content Policy)
- در بخش سیاست‌های محتوای هوش مصنوعی گوگل‌پلی اعلام کنید که اپ از مدل‌های مولد **Gemini (از طریق Firebase AI Logic)** برای تولید پیش‌نویس پاسخ مشتری، متن پست شبکه‌های اجتماعی و تصویرسازی محصول استفاده می‌کند.
- قابلیت‌های رعایت‌شده در اپ:
  - نمایش برچسب شفاف **«تولیدشده با هوش مصنوعی»** روی محتوای تولیدشده در استودیو محتوا.
  - امکان **ویرایش دستی کامل** پیش از انتشار در ربات بله.
  - فیلتر ایمنی محتوا (عدم انتشار محتوای خلاف سیاست) و دکمه **گزارش / حذف محتوای نامناسب**.

### ۵) بررسی نهایی نسخه و کلیدها
- در هر انتشار جدید، `versionCode` و `versionName` را در `app/build.gradle.kts` افزایش دهید.
- فایل `mapping.txt` تولیدشده توسط R8 را همراه نسخه AAB در Play Console بارگذاری کنید تا گزارش‌های ANR و Crash خوانا باشند.
