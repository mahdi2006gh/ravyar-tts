<div dir="rtl">

# 🎙️ راوی‌یار (Ravyar-TTS)

**موتور تبدیل متن به گفتار فارسی؛ کاملاً آفلاین، متن‌باز، سبک و مجهز به تشخیص عصبی کسره اضافه برای اندروید**

[![Platform](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](https://github.com/mahdi2006gh/ravyar-tts/releases)
[![Size](https://img.shields.io/badge/APK%20Size-~40.6%20MB-blue)](https://github.com/mahdi2006gh/ravyar-tts/releases)
[![Runtime](https://img.shields.io/badge/Engine-ONNX%20Runtime%20FP16-orange)](https://onnxruntime.ai/)
[![License](https://img.shields.io/badge/License-MIT-green)](LICENSE)
[![Offline](https://img.shields.io/badge/Privacy-100%25%20Offline-success)]()

**راوی‌یار** یک سرویس سیستمی تبدیل متن به گفتار (`TextToSpeechService`) برای اندروید است که برای پر کردن یک خلأ واقعی ساخته شده: داشتن صدایی طبیعی، ادبی و روان برای خواندن متون سنگین (مانند کتاب‌های حقوقی، ادبی و دانشگاهی) و استفاده روزمره در **TalkBack**، بدون نیاز به اینترنت و با حجم حدود ۴۰ مگابایت.

---

## تفاوت راوی‌یار با سایر مدل‌های گیت‌هاب و سرویس‌های اینترنتی چیست؟

بیشتر پروژه‌های TTS فارسی موجود در اینترنت یا به دلیل وابستگی به `eSpeak-NG` در تلفظ فارسی دچار خطای جدی هستند، یا مدل‌های سنگین پایتونی‌اند که فقط روی سرور و کارت گرافیک اجرا می‌شوند. جدول زیر جایگاه دقیق **راوی‌یار** را نشان می‌دهد:

| ویژگی | راوی‌یار (Ravyar-TTS) | eSpeak-NG / موتورهای قدیمی | مدل‌های خام Piper در گیت‌هاب | مدل‌های عصبی سنگین (XTTS، Bark و...) | سرویس‌های آنلاین و ابری |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **اجرای ۱۰۰٪ آفلاین روی CPU گوشی** | ✅ بله | ✅ بله | ⚠️ نیازمند بیلد دستی | ❌ نیازمند GPU / رم بالا | ❌ وابسته به اینترنت |
| **تشخیص عصبی کسره اضافه و هم‌نویسه** | ✅ بله (`ByT5 G2P`) | ❌ مبتنی بر قانون | ❌ وابسته به eSpeak | ✅ بله | ✅ بله |
| **کیفیت صدا برای مطالعه طولانی** | ✅ طبیعی و ادبی | ❌ رباتیک و خسته‌کننده | ⚠️ آسیب‌دیده از غلط‌خوانی | ✅ بسیار طبیعی | ✅ طبیعی |
| **سرویس سیستمی اندروید (TalkBack / کتاب‌خوان)** | ✅ نصب مستقیم (APK) | ✅ بله | ❌ عمدتاً Python/CLI | ❌ خیر | ⚠️ محدود یا غیرممکن |
| **حجم کل برنامه** | **~۴۰ مگابایت (FP16)** | بسیار کم | ۱۰۰+ مگابایت | ۱ تا ۵ گیگابایت | وابسته به سرور |
| **پشتیبانی از گوشی‌های ۳۲ بیتی قدیمی** | ✅ نسخه Universal | ✅ بله | ❌ عمدتاً فقط ۶۴ بیتی | ❌ خیر | ✅ بله |
| **حفظ حریم خصوصی و رایگان بودن** | ✅ متن‌باز و بدون ردیابی | ✅ بله | ✅ بله | ✅ بله | ❌ پولی / ارسال متن به سرور |

---

## چرا معماری راوی‌یار متفاوت است؟ (نقاط قوت کلیدی)

### ۱. حل ریشه‌ای مشکل «کسره اضافه» و هم‌نویسه‌ها
پاشنه‌آشیل تقریباً تمام موتورهای متن‌باز فارسی (حتی نسخه‌های معمولی **Piper** در گیت‌هاب) استفاده از `eSpeak-NG` به عنوان لایه واج‌نگار (Phonemizer) است. چون زبان فارسی بدون اعراب نوشته می‌شود، روش‌های مبتنی بر قانون نمی‌توانند کسره‌های اضافه زنجیره‌ای یا کلمات هم‌نویسه (مثل *مُهر دادگاه* در برابر *مِهر و محبت*) را از بافت جمله تشخیص دهند.

**راوی‌یار** به جای eSpeak، از یک مدل عصبی اختصاصی (`persian-g2p-tiny` مبتنی بر معماری ByT5) به عنوان مغز اول استفاده می‌کند تا پیش از تولید صدا، تلفظ دقیق مصوت‌های کوتاه و کسره‌ها را بر اساس معنای جمله استخراج کند.

### ۲. بهینه‌سازی واقعی برای موبایل (FP16 روی ONNX Runtime)
بسیاری از مدل‌های هوش مصنوعی در گیت‌هاب فقط در نوت‌بوک و روی سرور کار می‌کنند. در راوی‌یار وزن‌های مدل صوتی `Piper VITS (ganji_adabi-medium)` با دقت **FP16** بهینه‌سازی شده‌اند تا:
* حجم کل اپلیکیشن (به همراه هر دو مدل عصبی و موتور ONNX) به حدود **۴۰.۶ مگابایت** برسد (نصف حجم معمول بدون افت محسوس در شفافیت صدا).
* تولید صدا به‌صورت زنده و بدون نیاز به اینترنت روی پردازنده معمولی گوشی (CPU) انجام شود.
* نسخه `universal` (۴۶.۴ مگابایت) روی گوشی‌های اقتصادی و ۳۲ بیتی (`armeabi-v7a`) نیز بدون مشکل نصب و اجرا شود.

### ۳. یکپارچگی کامل با اکوسیستم اندروید
راوی‌یار سرویس استاندارد **`TextToSpeechService`** اندروید را پیاده‌سازی می‌کند. پس از فعال‌سازی در تنظیمات گوشی، به‌طور خودکار داخل تمام برنامه‌های سازگار کار می‌کند:
* **دسترس‌پذیری:** صفحه‌خوان **TalkBack** برای کاربران نابینا و کم‌بینا.
* **کتاب‌خوان‌ها:** Moon+ Reader، ReadEra، Librera، PocketBook و سایر اپلیکیشن‌های مطالعه PDF و EPUB.

### ۴. لایه پردازش زبان فارسی (Kotlin)
* **نرمال‌سازی هوشمند فارسی:** تبدیل دقیق اعداد، تاریخ‌ها، ساعت‌ها و درصدها به خوانش صحیح فارسی.
* **لحن‌دهی علائم نگارشی:** تمایز آهنگ گفتار در جملات خبری، پرسشی (`؟`) و تعجبی (`!`).
* **دیکشنری تلفظ شخصی:** امکان تعریف تلفظ دلخواه برای نام‌های خاص، اختصارات و واژه‌های تخصصی.
* **خروجی فایل صوتی (WAV):** ذخیره مستقیم متن خوانده‌شده به صورت فایل صوتی باکیفیت و آفلاین.

---

## جریان پردازش (Pipeline)

1. **متن ورودی خام** ← دریافت از اپلیکیشن، TalkBack یا محیط تست برنامه
2. **لایه نرمال‌سازی Kotlin** ← اعمال دیکشنری شخصی، بازنویسی اعداد/تاریخ/درصد و تنظیم علائم نگارشی
3. **واج‌نگاری عصبی (`persian-g2p-tiny` / ONNX)** ← تشخیص کسره اضافه، مصوت‌های کوتاه و تبدیل به فونتیک (IPA)
4. **سنتز صدا (`Piper VITS ganji_adabi-medium` / FP16 ONNX)** ← تولید موج صوتی طبیعی و ادبی
5. **خروجی نهایی** ← پخش زنده از طریق سرویس سیستمی اندروید یا ذخیره به صورت فایل `WAV`

---

## نصب و راه‌اندازی

فایل متناسب با گوشی خود را از صفحه **[Releases](https://github.com/mahdi2006gh/ravyar-tts/releases)** دانلود و نصب کنید:

* **`Ravyar-TTS-v1.0.0-arm64.apk`** (~40.6 MB): پیشنهادی برای اکثر گوشی‌های اندروید ۱۰ به بالا (معماری ۶۴ بیتی).
* **`Ravyar-TTS-v1.0.0-universal.apk`** (~46.4 MB): مناسب برای گوشی‌های ۳۲ بیتی یا دستگاه‌هایی که در نصب نسخه `arm64` خطای ناسازگاری می‌دهند.

### فعال‌سازی به عنوان موتور پیش‌فرض اندروید
1. وارد **تنظیمات گوشی (Settings)** شوید.
2. عبارت **Text-to-speech** یا **تبدیل نوشتار به گفتار** را جستجو کنید (معمولاً در بخش *Accessibility / دسترس‌پذیری* یا *General management*).
3. در قسمت **Preferred engine (موتور برگزیده)**، گزینه **راوی‌یار** را انتخاب کنید.

---

## بیلد از سورس (Build from Source)

به دلیل سبک نگه داشتن مخزن گیت، فایل‌های باینری مدل‌های `.onnx` در بخش **Releases** قرار گرفته‌اند:
1. مخزن را کلون کنید.
2. فایل `ravyar-models-v1.0.0.zip` را از بخش [Releases](https://github.com/mahdi2006gh/ravyar-tts/releases/tag/v1.0.0) دانلود کرده و در مسیر `app/src/main/assets/` استخراج کنید.
3. با Gradle 8.7 و Java 17 دستور `gradle assembleRelease -PabiList=arm64-v8a` را اجرا کنید.

---

## امنیت، اصالت فایل‌ها و مجوزها

* تمامی نسخه‌های رسمی راوی‌یار با کلید رمزنگاری اختصاصی و دائمی (`com.ravyar.tts`) امضا می‌شوند تا آپدیت‌های آینده بدون پاک شدن تنظیمات و دیکشنری کاربران نصب شوند. کدهای اعتبارسنجی **`SHA-256`** همراه هر نسخه در فایل `SHA256SUMS.txt` منتشر می‌شود.
* کد منبع پروژه تحت مجوز **[MIT](LICENSE)** منتشر شده است. جزئیات مجوز کتابخانه‌ها و مدل‌های متن‌باز مورد استفاده در فایل **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)** درج شده است.

---

## مشارکت در توسعه (Contributing)

اگر در خوانش واژه‌ای خاص خطایی دیدید، پیشنهادی برای بهبود نرمال‌ساز فارسی دارید یا مایل به مشارکت در کدنویسی و تست روی دستگاه‌های مختلف هستید، در بخش **Issues** ثبت کنید یا **Pull Request** بفرستید.

</div>

---

## English Overview

**Ravyar-TTS** (`com.ravyar.tts`) is a lightweight, **100% offline, open-source Persian Text-to-Speech (TTS) engine for Android** implemented as a native `TextToSpeechService` (compatible with TalkBack and e-book readers).

### Key Highlights
* **Neural Persian G2P (No eSpeak-NG frontend):** Combines `persian-g2p-tiny` (ByT5-based) with an **FP16-optimized Piper VITS (`ganji_adabi-medium`)** voice model on **ONNX Runtime**, solving Persian *ezafe* (کسره اضافه) and homograph disambiguation completely on-device.
* **Compact Mobile Footprint:** ~**40.6 MB** `arm64` APK and ~**46.4 MB** `universal` APK (with 32-bit `armeabi-v7a` support), running smoothly on mobile CPUs without internet access.
* **System-Wide Android Integration:** Works natively with TalkBack, Moon+ Reader, ReadEra, and any Android TTS client, with a Kotlin Persian normalizer, punctuation prosody rules, custom pronunciation dictionary, and offline WAV export.

Download signed APKs from [Releases](https://github.com/mahdi2006gh/ravyar-tts/releases) (Android 10 / API 29+). Licensed under the [MIT License](LICENSE); see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for upstream attributions.
