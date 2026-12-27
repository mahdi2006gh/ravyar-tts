#!/usr/bin/env python3
"""Reproducible CPU benchmark & sample WAV generator for RavyarTTS v3.0.0."""
from __future__ import annotations

import json
import os
import platform
import statistics
import sys
from pathlib import Path

import onnxruntime as ort
import psutil

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets"
SAMPLES = ROOT / "samples"
sys.path.insert(0, str(Path(__file__).resolve().parent))
from ravyar_cpu_engine import RavyarCpuEngine

SAMPLE_CASES = [
    {
        "id": "01_intro_persian",
        "title_fa": "معرفی کوتاه راوی‌یار ۳.۰.۰",
        "category": "معرفی فارسی (G2P + VITS)",
        "use_zero_g2p": False,
        "text": "سلام! صدایی که هم‌اکنون می‌شنوید، مستقیم از موتور کاملاً آفلاین راوی‌یار نسخه‌ی سوم پخش می‌شود.",
    },
    {
        "id": "02_talkback_fast_ui",
        "title_fa": "واکنش سریع منوی صفحه‌خوان (Zero-G2P)",
        "category": "کوتاه / منو (Zero-G2P)",
        "use_zero_g2p": True,
        "text": "تنظیمات صدا و اعلان‌ها",
    },
    {
        "id": "03_long_sentence_prosody",
        "title_fa": "جمله‌ی بلند ویرگول‌دار با پیوستگی لحن",
        "category": "جمله‌ی بلند ویرگول‌دار",
        "use_zero_g2p": False,
        "text": (
            "وقتی متن پر از ویرگول و جزئیات است، راوی‌یار دیگر وسط راه نفس کم نمی‌آورد، "
            "لحن جمله را نیمه‌کاره رها نمی‌کند و بدون مکث‌های آزاردهنده، یک‌نفس و پیوسته تا نقطه‌ی پایان پیش می‌رود."
        ),
    },
    {
        "id": "04_bilingual_tech",
        "title_fa": "خوانش یکپارچه‌ی دوزبانه (فارسی + فناوری انگلیسی)",
        "category": "دوزبانه‌ی فارسی و انگلیسی",
        "use_zero_g2p": False,
        "text": (
            "هنگام کار با TalkBack روی گوشی Samsung و سیستم Android، "
            "فایل‌های PDF و APK در Telegram و WhatsApp همراه با Bluetooth و USB کاملاً روان خوانده می‌شوند."
        ),
    },
    {
        "id": "05_persian_natural_question",
        "title_fa": "لحن محاوره‌ای و پرسشی طبیعی",
        "category": "لحن پرسشی و مکث طبیعی",
        "use_zero_g2p": False,
        "text": "شنیدن متن‌های روزمره، پیام‌ها و کتاب‌ها با این شفافیت و سرعت، چطور به نظرتان می‌رسد؟",
    },
]


def get_cpu_name() -> str:
    try:
        for ln in Path("/proc/cpuinfo").read_text(encoding="utf-8", errors="ignore").splitlines():
            if "model name" in ln:
                return ln.split(":", 1)[1].strip()
    except Exception:
        pass
    return platform.processor() or platform.machine()


def run_benchmarks(repeats: int = 3) -> dict:
    proc = psutil.Process(os.getpid())
    logical_cores = os.cpu_count() or 2
    thread_configs = sorted({t for t in (1, 2, 4) if t <= max(logical_cores, 1)})
    primary_threads = max(thread_configs)

    cpu_info = {
        "cpu_model": get_cpu_name(),
        "logical_cores": logical_cores,
        "os": f"{platform.system()} {platform.release()} ({platform.machine()})",
        "python": platform.python_version(),
        "onnxruntime": ort.__version__,
    }
    print(f"CPU: {cpu_info['cpu_model']} | Cores: {logical_cores} | ORT: {ort.__version__}")

    # ۱. اندازه‌گیری مقیاس‌پذیری بر اساس تعداد رشته روی یک جمله‌ی استاندارد
    scaling = []
    scale_text = SAMPLE_CASES[0]["text"]
    for th in thread_configs:
        eng = RavyarCpuEngine(ASSETS, intra_threads=th)
        eng.synthesize("سلام", use_zero_g2p=True)  # warmup
        runs = [eng.synthesize(scale_text, use_zero_g2p=False) for _ in range(repeats)]
        med_g2p = statistics.median(r["g2p_ms"] for r in runs)
        med_vits = statistics.median(r["vits_ms"] for r in runs)
        med_tot = statistics.median(r["total_ms"] for r in runs)
        aud = runs[0]["audio_sec"]
        rtf = (med_tot / 1000.0) / aud if aud > 0 else 0.0
        rss_mb = proc.memory_info().rss / (1024 * 1024)
        row = {
            "threads": th,
            "load_ms": round(eng.load_time_ms, 1),
            "g2p_ms": round(med_g2p, 1),
            "vits_ms": round(med_vits, 1),
            "total_ms": round(med_tot, 1),
            "audio_sec": round(aud, 2),
            "rtf": round(rtf, 4),
            "xrt": round(1.0 / rtf, 1) if rtf > 0 else 0.0,
            "rss_mb": round(rss_mb, 1),
        }
        scaling.append(row)
        print(f"  [threads={th}] total={row['total_ms']}ms (G2P={row['g2p_ms']}ms, VITS={row['vits_ms']}ms) | audio={row['audio_sec']}s | RTF={row['rtf']} ({row['xrt']}x RT) | RSS={row['rss_mb']} MB")

    # ۲. اجرای بنچمارک کامل و ذخیره‌ی ۵ فایل WAV نمونه با بهترین تنظیم رشته
    eng = RavyarCpuEngine(ASSETS, intra_threads=primary_threads)
    eng.synthesize("سلام", use_zero_g2p=True)  # warmup

    cases_out = []
    SAMPLES.mkdir(parents=True, exist_ok=True)
    for case in SAMPLE_CASES:
        runs = [eng.synthesize(case["text"], use_zero_g2p=case["use_zero_g2p"]) for _ in range(repeats)]
        best = runs[0]
        wav_path = SAMPLES / f"{case['id']}.wav"
        eng.save_wav(wav_path, best["wav"], best["sample_rate"])

        med_g2p = statistics.median(r["g2p_ms"] for r in runs)
        med_vits = statistics.median(r["vits_ms"] for r in runs)
        med_tot = statistics.median(r["total_ms"] for r in runs)
        aud = best["audio_sec"]
        rtf = (med_tot / 1000.0) / aud if aud > 0 else 0.0
        entry = {
            "id": case["id"],
            "file": f"samples/{case['id']}.wav",
            "size_kb": round(wav_path.stat().st_size / 1024.0, 1),
            "title_fa": case["title_fa"],
            "category": case["category"],
            "text": case["text"],
            "used_zero_g2p": best["used_zero_g2p"],
            "g2p_ms": round(med_g2p, 1),
            "vits_ms": round(med_vits, 1),
            "total_ms": round(med_tot, 1),
            "audio_sec": round(aud, 2),
            "rtf": round(rtf, 4),
            "xrt": round(1.0 / rtf, 1) if rtf > 0 else 0.0,
        }
        cases_out.append(entry)
        print(f"  [WAV] {entry['file']} ({entry['size_kb']} KB, {entry['audio_sec']}s) | total={entry['total_ms']}ms | RTF={entry['rtf']} ({entry['xrt']}x RT)")

    report = {
        "system": cpu_info,
        "primary_threads": primary_threads,
        "repeats": repeats,
        "thread_scaling": scaling,
        "cases": cases_out,
        "peak_rss_mb": round(proc.memory_info().rss / (1024 * 1024), 1),
    }
    out_json = ROOT / "benchmarks/results_cpu.json"
    out_json.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"\nSaved benchmark report -> {out_json}")
    return report


if __name__ == "__main__":
    run_benchmarks()
