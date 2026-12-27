<div dir="rtl">

# راوی‌یار (RavyarTTS) — نسخه‌ی 3.0.0

**موتور تبدیل متن به گفتار کاملاً آفلاین و دوزبانه‌ی فارسی و انگلیسی برای اندروید و صفحه‌خوان‌ها (TalkBack)**

[![Version](https://img.shields.io/badge/Version-3.0.0-2ea44f?style=flat-square)](https://github.com/mahdi2006gh/ravyar-tts/releases/tag/v3.0.0)
[![Tests](https://img.shields.io/badge/Tests-7%2F7%20Passed-2ea44f?style=flat-square)](#تستهای-خودکار-و-تضمین-کیفیت)
[![Platform](https://img.shields.io/badge/Platform-Android%20%7C%20CPU%20ONNX-3ddc84?style=flat-square)](#نصب-و-راهاندازی-اندروید)
[![Offline](https://img.shields.io/badge/Mode-100%25%20Offline-orange?style=flat-square)](#قابلیتهای-کلیدی-نسخه-300)

راوی‌یار یک موتور متن‌به-گفتار (`TextToSpeechService`) کاملاً آفلاین با صدای دوزبانه‌ی **لدا** است که برای **طبیعی بودن لحن در جملات بلند**، **خوانش یکپارچه‌ی فارسی و انگلیسی بدون پرش صدا** و **سرعت بلادرنگ در صفحه‌خوان TalkBack** طراحی شده است.

---

## نمونه‌های صوتی (Audio Samples)

برای شنیدن مستقیم در مرورگر می‌توانید [صفحه‌ی دموی صوتی راوی‌یار (GitHub Pages)](https://mahdi2006gh.github.io/ravyar-tts/) را باز کنید یا فایل‌های صوتی زیر را مستقیم بشنوید و دانلود کنید:

| عنوان نمونه | مدت صوت | حجم | فایل صوتی |
|---|---:|---:|---|
| **معرفی کوتاه راوی‌یار ۳.۰.۰** | 6.99s | 301.0 KB | [پخش / دانلود WAV](https://github.com/mahdi2006gh/ravyar-tts/raw/main/samples/01_intro_persian.wav) |
| **واکنش سریع منوی صفحه‌خوان (Zero-G2P)** | 1.92s | 82.5 KB | [پخش / دانلود WAV](https://github.com/mahdi2006gh/ravyar-tts/raw/main/samples/02_talkback_fast_ui.wav) |
| **جمله‌ی بلند ویرگول‌دار با پیوستگی لحن** | 13.65s | 588.0 KB | [پخش / دانلود WAV](https://github.com/mahdi2006gh/ravyar-tts/raw/main/samples/03_long_sentence_prosody.wav) |
| **خوانش یکپارچه‌ی دوزبانه (فارسی + فناوری انگلیسی)** | 10.75s | 463.0 KB | [پخش / دانلود WAV](https://github.com/mahdi2006gh/ravyar-tts/raw/main/samples/04_bilingual_tech.wav) |
| **لحن محاوره‌ای و پرسشی طبیعی** | 6.83s | 294.0 KB | [پخش / دانلود WAV](https://github.com/mahdi2006gh/ravyar-tts/raw/main/samples/05_persian_natural_question.wav) |

---

## قابلیت‌های کلیدی نسخه‌ی 3.0.0

- **صدای دوزبانه‌ی یکپارچه‌ی لدا:** خوانش روان متن‌های فارسی و انگلیسی با یک صدای واحد، حفظ کسره‌ی اضافه پیرامون واژه‌های انگلیسی و بدون مکث تغییر زبان.
- **خط لوله‌ی موازی (Async Prefetch) و پیوستگی جملات بلند:** تولید قطعه‌ی بعدی در پس‌زمینه هم‌زمان با پخش قطعه‌ی فعلی، شروع سریع برای حذف تأخیر ابتدای پاراگراف، حفظ ویرگول‌های داخلی و مدیریت خط‌شکنی‌های تکی.
- **مسیر سریع Zero-G2P با بیش از ۱۵٬۶۰۰ واژه‌ی فارسی:** کاهش چشمگیر فراخوانی ByT5 هنگام جابه‌جایی در منوها، واکنش آنی در TalkBack و کاهش مصرف رم و باتری.
- **پشتیبانی کامل از اعراب فارسی (`َ ِ ُ ّ ْ ً ٌ ٍ`)** و **بیش از ۲٬۲۰۰ ایموجی فارسی**.
- **واژه‌نامه‌ی تخصصی موبایل و صفحه‌خوان انگلیسی (~۴۸۸ واژه):** خوانش دقیق مخفف‌ها (`APK`, `PDF`, `USB`, `VPN`)، ترکیبات حرف و عدد (`5G`, `A57`) و جداسازی خودکار کلمات چسبیده‌ی فارسی و انگلیسی.
- **بهینه‌سازی رم و کاهش حجم نصب:** آزادسازی هوشمند آرنای ONNX، حذف کتابخانه‌های بلااستفاده (`mips`/`armeabi`) و کاهش حدود ۵ مگابایتی حجم APK.

---

## بنچمارک واقعی CPU (ONNX Runtime)

آزمون زیر با اسکریپت قابل تکرار [`benchmarks/benchmark_cpu.py`](benchmarks/benchmark_cpu.py) (میانه از 3 بار اجرا پس از Warmup) ثبت شده است:

- **پردازنده:** `Intel(R) Xeon(R) CPU @ 2.20GHz` (2 هسته‌ی منطقی)
- **محیط اجرا:** `Linux 6.6.159+ (x86_64)` • Python `3.13.18` • ONNX Runtime `1.32.0`
- **اوج مصرف رم فرآیند (RSS):** `721.5 MB`

### عملکرد بر اساس نوع متن (2 رشته‌ی CPU)

| سناریو | مسیر پردازش | زمان G2P | زمان VITS | زمان کل تولید | مدت صوت | RTF (سرعت نسبت به زمان واقعی) |
|---|---|---:|---:|---:|---:|---:|
| معرفی فارسی (G2P + VITS) | ByT5 + VITS | 899.7 ms | 887.5 ms | **1750.3 ms** | 6.99 s | **0.2504** (4.0x) |
| کوتاه / منو (Zero-G2P) | ByT5 + VITS | 129.3 ms | 238.5 ms | **355.1 ms** | 1.92 s | **0.1854** (5.4x) |
| جمله‌ی بلند ویرگول‌دار | ByT5 + VITS | 1502.2 ms | 2221.0 ms | **3723.2 ms** | 13.65 s | **0.2727** (3.7x) |
| دوزبانه‌ی فارسی و انگلیسی | ByT5 + VITS | 281.8 ms | 1265.2 ms | **1548.9 ms** | 10.75 s | **0.1441** (6.9x) |
| لحن پرسشی و مکث طبیعی | ByT5 + VITS | 502.4 ms | 815.1 ms | **1320.9 ms** | 6.83 s | **0.1935** (5.2x) |

### مقیاس‌پذیری بر اساس تعداد رشته‌ی CPU

| تعداد رشته | زمان بارگذاری مدل‌ها | زمان G2P | زمان VITS | زمان کل | RTF (xRT) | مصرف رم (RSS) |
|---|---:|---:|---:|---:|---:|---:|
| 1 رشته | 1759.3 ms | 1117.3 ms | 1177.8 ms | **2295.2 ms** | **0.3284** (3.0x) | 393.4 MB |
| 2 رشته | 1216.4 ms | 781.2 ms | 890.6 ms | **1671.8 ms** | **0.2392** (4.2x) | 474.0 MB |

> *نکته: مقدار `RTF` کمتر از `1.0` به معنای تولید سریع‌تر از زمان واقعی است (برای نمونه `RTF = 0.25` یعنی ۴ برابر سریع‌تر از سرعت پخش).*

---

## تست‌های خودکار و تضمین کیفیت

همه‌ی **7 از 7** آزمون خودکار ([`benchmarks/test_pipeline.py`](benchmarks/test_pipeline.py)) با موفقیت پاس شده‌اند:

| نام آزمون | وضعیت | جزئیات اندازه‌گیری‌شده |
|---|---|---|
| `required_assets` | ✅ PASS | 7/7 assets present |
| `fa_lexicon_alphabet` | ✅ PASS | 15630 entries, 0 incompatible chars |
| `en_tech_ipa_compat` | ✅ PASS | 488 entries, 0 missing IPA symbols |
| `fa_emoji_dictionary` | ✅ PASS | 2202 Persian emoji entries |
| `zero_g2p_fast_path` | ✅ PASS | zero_g2p=True, g2p=0.24ms, audio=0.70s |
| `bilingual_audio_quality` | ✅ PASS | audio=4.01s, RMS=0.0854, RTF=0.181 |
| `long_sentence_continuity` | ✅ PASS | audio=8.12s, internal_comma_preserved=True |

### اجرای دوباره‌ی تست‌ها و بنچمارک روی سیستم خودتان

```bash
pip install -r benchmarks/requirements.txt
python benchmarks/test_pipeline.py
python benchmarks/benchmark_cpu.py
```

---

## نصب و راه‌اندازی (اندروید)

فایل‌های نصب امضاشده در بخش [Releases](https://github.com/mahdi2006gh/ravyar-tts/releases/tag/v3.0.0) قرار دارند:

1. **`RavyarTTS_v3.0.0-arm64-v8a-signed.apk` (~۴۵ مگابایت):** پیشنهادی برای گوشی‌های اندرویدی ۶۴ بیتی.
2. **`RavyarTTS_v3.0.0-universal-signed.apk` (~۵۱ مگابایت):** نسخه‌ی جامع ۳۲ و ۶۴ بیتی برای دستگاه‌های قدیمی‌تر.

پس از نصب، از مسیر **تنظیمات ← تبدیل نوشتار به گفتار (Text-to-speech output)** موتور **راوی‌یار** را انتخاب کنید. در صورت به‌روزرسانی از نسخه‌ی قبلی، یک‌بار روی **توقف اجباری (Force Stop)** بزنید.

---

## قدردانی و منابع متن‌باز (Acknowledgments)

توسعه‌ی راوی‌یار نسخه‌ی ۳.۰.۰ با تکیه بر روح هم‌افزایی دنیای متن‌باز و بهره‌گیری از پژوهش‌ها، مدل‌ها و داده‌های ارزشمند جامعه‌ی توسعه‌دهندگان ممکن شد:

- **شادیار خدایاری (Shadyar Khodayari) و [eSpeak NG](https://github.com/espeak-ng/espeak-ng):** برای گردآوری و توسعه‌ی داده‌های واژه‌نامه‌ی استثنائات فارسی (`fa_lexicon.tsv`) و دیکشنری ایموجی فارسی (`fa_emoji.tsv`) مبتنی بر [مخزن واژه‌نامه و ایموجی فارسی](https://github.com/espeak-ng/espeak-ng/tree/master/dictsource).
- **[مدل و پروژه‌ی مانا (Mana TTS)](https://github.com/MahtaFetrat/ManaTTS-Persian-Tacotron2-Model):** برای ارائه‌ی مدل و داده‌های باز گفتار فارسی.
- **[مخزن Persian G2P اثر مهدی اللهیاری](https://huggingface.co/OncillaAI):** برای توسعه‌ی مدل آوانویسی عصبی فارسی (ByT5 G2P) و پژوهش‌های باز گفتار فارسی.
- **[Ailin-TTS](https://github.com/seros66/Ailin-TTS) و [Pokka / pokka-ava](https://github.com/Hashemian01/pokka-ava):** برای ایده‌های مهندسی در مسیر سریع Zero-G2P، حل‌کننده‌ی اعراب فارسی، تراز دقیق بافر PCM و مدیریت خط‌شکنی‌های متن فارسی.
- **[ONNX Runtime](https://github.com/microsoft/onnxruntime)** و **[Sonic](https://github.com/waywardgeek/sonic)**: برای زیرساخت استنتاج آفلاین و تغییر سرعت گفتار.

> جزئیات کامل مجوزهای نرم‌افزارها، مدل‌ها و واژه‌نامه‌های شخص ثالث در فایل [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md) ثبت شده است.

---

## ارتباط و بازخورد

- **کانال تلگرام:** [RavyarTTS](https://t.me/RavyarTTS)
- **گزارش خطا و پیشنهادها:** بخش [Issues](https://github.com/mahdi2006gh/ravyar-tts/issues)

</div>
