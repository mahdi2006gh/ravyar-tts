#!/usr/bin/env python3
"""Automated asset, lexicon, and ONNX synthesis integrity tests for RavyarTTS v3.0.0."""
from __future__ import annotations

import json
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets"
sys.path.insert(0, str(Path(__file__).resolve().parent))
from ravyar_cpu_engine import RavyarCpuEngine


def run_tests() -> dict:
    results = []

    def check(name: str, cond: bool, detail: str):
        results.append({"name": name, "passed": bool(cond), "detail": detail})
        status = "PASS" if cond else "FAIL"
        print(f"[{status}] {name}: {detail}")
        if not cond:
            raise AssertionError(f"{name} failed: {detail}")

    # ۱. وجود فایل‌های اصلی در assets
    req_files = [
        "fa_IR-leda-bilingual.onnx",
        "g2p_encoder.onnx",
        "g2p_decoder.onnx",
        "leda_config.json",
        "fa_lexicon.tsv",
        "en_tech_lexicon.tsv",
        "fa_emoji.tsv",
    ]
    missing = [f for f in req_files if not (ASSETS / f).is_file()]
    check("required_assets", not missing, f"{len(req_files) - len(missing)}/{len(req_files)} assets present")

    cfg = json.loads((ASSETS / "leda_config.json").read_text(encoding="utf-8"))
    r1_keys = set(cfg["r1_to_espeak"].keys())
    pm_keys = set(cfg["phoneme_id_map"].keys())

    # ۲. تطابق الفبای fa_lexicon.tsv با r1_to_espeak
    fa_lines = (ASSETS / "fa_lexicon.tsv").read_text(encoding="utf-8").splitlines()
    bad_fa = set()
    for ln in fa_lines:
        if "\t" in ln:
            bad_fa.update(set(ln.split("\t", 1)[1].strip()) - r1_keys)
    check("fa_lexicon_alphabet", not bad_fa and len(fa_lines) >= 15000, f"{len(fa_lines)} entries, 0 incompatible chars")

    # ۳. تطابق کاراکترهای IPA در en_tech_lexicon.tsv با phoneme_id_map لدا
    en_lines = (ASSETS / "en_tech_lexicon.tsv").read_text(encoding="utf-8").splitlines()
    bad_en = set()
    for ln in en_lines:
        if "\t" in ln:
            ipa = ln.split("\t", 1)[1].strip()
            for ch in ipa:
                if ch not in pm_keys and ch != " ":
                    bad_en.add(ch)
    check("en_tech_ipa_compat", not bad_en and len(en_lines) >= 400, f"{len(en_lines)} entries, 0 missing IPA symbols")

    # ۴. سلامت فایل ایموجی فارسی
    emo_lines = [ln for ln in (ASSETS / "fa_emoji.tsv").read_text(encoding="utf-8").splitlines() if "\t" in ln]
    check("fa_emoji_dictionary", len(emo_lines) >= 2000, f"{len(emo_lines)} Persian emoji entries")

    # ۵. بارگذاری موتور و تست مسیر Zero-G2P
    eng = RavyarCpuEngine(ASSETS, intra_threads=2)
    z_out = eng.synthesize("سلام", use_zero_g2p=True)
    check(
        "zero_g2p_fast_path",
        z_out["used_zero_g2p"] and z_out["audio_sec"] > 0.25,
        f"zero_g2p={z_out['used_zero_g2p']}, g2p={z_out['g2p_ms']:.2f}ms, audio={z_out['audio_sec']:.2f}s",
    )

    # ۶. تست تولید صوت فارسی + انگلیسی (دوزبانه) و سلامت سیگنال صوتی
    bi_out = eng.synthesize("برنامه Telegram روی گوشی Android بدون مکث اجرا می‌شود.", use_zero_g2p=False)
    wav = bi_out["wav"]
    rms = float(np.sqrt(np.mean(wav ** 2))) if wav.size else 0.0
    has_nan = bool(np.isnan(wav).any() or np.isinf(wav).any())
    check(
        "bilingual_audio_quality",
        (not has_nan) and bi_out["audio_sec"] > 1.5 and rms > 0.02,
        f"audio={bi_out['audio_sec']:.2f}s, RMS={rms:.4f}, RTF={bi_out['rtf']:.3f}",
    )

    # ۷. تست جمله‌ی بلند ویرگول‌دار
    long_text = (
        "وقتی متن طولانی و دارای ویرگول است، راوی‌یار بدون افت لحن میانی، "
        "جمله را یکپارچه و پیوسته تا پایان می‌خواند."
    )
    long_out = eng.synthesize(long_text, use_zero_g2p=False)
    check(
        "long_sentence_continuity",
        long_out["audio_sec"] > 3.0 and ("," in long_out["ipa"]),
        f"audio={long_out['audio_sec']:.2f}s, internal_comma_preserved={',' in long_out['ipa']}",
    )

    summary = {"passed": sum(1 for r in results if r["passed"]), "total": len(results), "tests": results}
    out_path = ROOT / "benchmarks/test_results.json"
    out_path.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"\nAll {summary['passed']}/{summary['total']} automated tests passed.")
    return summary


if __name__ == "__main__":
    run_tests()
