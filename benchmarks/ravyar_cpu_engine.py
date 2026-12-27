#!/usr/bin/env python3
"""Minimal reproducible Python inference wrapper for RavyarTTS v3.0.0 ONNX models."""
from __future__ import annotations

import json
import re
import time
import wave
from pathlib import Path
from typing import Dict, List, Tuple

import numpy as np
import onnxruntime as ort

VOWELS = set("aAeoiu")
FA_DIAC_RE = re.compile(r"[\u064b-\u0652\u0670]")
EN_SPAN_RE = re.compile(r"[A-Za-z][A-Za-z0-9'\-]*")

LETTER_NAMES_EN = {
    "a": "eɪ", "b": "biː", "c": "siː", "d": "diː", "e": "iː", "f": "ɛf",
    "g": "dʒiː", "h": "eɪtʃ", "i": "aɪ", "j": "dʒeɪ", "k": "keɪ", "l": "ɛl",
    "m": "ɛm", "n": "ɛn", "o": "oʊ", "p": "piː", "q": "kjuː", "r": "ɑːɹ",
    "s": "ɛs", "t": "tiː", "u": "juː", "v": "viː", "w": "dʌbəljuː", "x": "ɛks",
    "y": "waɪ", "z": "ziː",
}


class RavyarCpuEngine:
    def __init__(self, assets_dir: Path, intra_threads: int = 4):
        self.assets_dir = Path(assets_dir)
        cfg_path = self.assets_dir / "leda_config.json"
        self.cfg = json.loads(cfg_path.read_text(encoding="utf-8"))
        self.r1_map: Dict[str, str] = self.cfg.get("r1_to_espeak", {})
        self.id_map: Dict[str, List[int]] = {
            k: (v if isinstance(v, list) else [int(v)])
            for k, v in self.cfg["phoneme_id_map"].items()
        }
        self.sample_rate: int = int(self.cfg.get("audio", {}).get("sample_rate", 22050))
        inf = self.cfg.get("inference", {})
        self.noise_scale: float = float(inf.get("noise_scale", 0.60))
        self.length_scale: float = float(inf.get("length_scale", 1.0))
        self.noise_w: float = float(inf.get("noise_w", 0.80))

        self.fa_lexicon = self._load_tsv(self.assets_dir / "fa_lexicon.tsv")
        self.en_tech = self._load_tsv(self.assets_dir / "en_tech_lexicon.tsv", lower=True)

        g2p_opts = ort.SessionOptions()
        g2p_opts.intra_op_num_threads = 1
        g2p_opts.inter_op_num_threads = 1
        g2p_opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED

        tts_opts = ort.SessionOptions()
        tts_opts.intra_op_num_threads = max(1, int(intra_threads))
        tts_opts.inter_op_num_threads = 1
        tts_opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL

        t0 = time.perf_counter()
        self.enc_sess = ort.InferenceSession(
            str(self.assets_dir / "g2p_encoder.onnx"), sess_options=g2p_opts, providers=["CPUExecutionProvider"]
        )
        self.dec_sess = ort.InferenceSession(
            str(self.assets_dir / "g2p_decoder.onnx"), sess_options=g2p_opts, providers=["CPUExecutionProvider"]
        )
        self.tts_sess = ort.InferenceSession(
            str(self.assets_dir / "fa_IR-leda-bilingual.onnx"), sess_options=tts_opts, providers=["CPUExecutionProvider"]
        )
        self.load_time_ms = (time.perf_counter() - t0) * 1000.0
        self.tts_inputs = {i.name for i in self.tts_sess.get_inputs()}
        self._sorted_phoneme_keys = sorted(self.id_map.keys(), key=len, reverse=True)

    @staticmethod
    def _load_tsv(path: Path, lower: bool = False) -> Dict[str, str]:
        out: Dict[str, str] = {}
        if not path.is_file():
            return out
        for ln in path.read_text(encoding="utf-8", errors="ignore").splitlines():
            if "\t" not in ln:
                continue
            k, v = ln.split("\t", 1)
            k = k.strip().replace("ي", "ی").replace("ك", "ک")
            if lower:
                k = k.lower()
            v = v.strip()
            if k and v:
                out[k] = v
        return out

    def run_byt5_g2p(self, text: str) -> str:
        utf8 = text.encode("utf-8")
        in_arr = np.array([[b + 3 for b in utf8] + [1]], dtype=np.int64)
        attn_arr = np.ones_like(in_arr, dtype=np.int64)
        eh = self.enc_sess.run(None, {"input_ids": in_arr, "attention_mask": attn_arr})[0]
        out_ids = [0]
        max_steps = min(max(len(text) * 3 + 16, 28), 220)
        for _ in range(max_steps):
            dec_in = np.array([out_ids], dtype=np.int64)
            logits = self.dec_sess.run(
                None,
                {
                    "decoder_input_ids": dec_in,
                    "encoder_hidden_states": eh,
                    "encoder_attention_mask": attn_arr,
                },
            )[0]
            nxt = int(np.argmax(logits[0, -1]))
            if nxt == 1:
                break
            out_ids.append(nxt)
        raw = bytes([v - 3 for v in out_ids[1:] if 3 <= v <= 258])
        return raw.decode("utf-8", errors="ignore").strip()

    def fa_to_repr1(self, span: str, use_zero_g2p: bool = True) -> Tuple[str, bool]:
        tokens = [t for t in span.strip().split() if t]
        if not tokens:
            return "", True
        if use_zero_g2p:
            resolved = []
            for idx, tok in enumerate(tokens):
                norm = tok.replace("ي", "ی").replace("ك", "ک")
                if norm == "و":
                    resolved.append("va" if idx == 0 else "o")
                elif norm in self.fa_lexicon:
                    resolved.append(self.fa_lexicon[norm])
                else:
                    resolved = None
                    break
            if resolved is not None:
                return " ".join(resolved), True
        clean = FA_DIAC_RE.sub("", " ".join(tokens))
        return self.run_byt5_g2p(clean), False

    def repr_word_to_leda_ipa(self, rw: str) -> str:
        if not rw:
            return ""
        bare = rw.lstrip("?").replace("-", "")
        if bare == "o":
            return self.r1_map.get("o", "o")
        suffix = ""
        stem = rw
        for suf, mapped in (("-ye", "-je"), ("-e", "-e"), ("-yo", "jo"), ("-vo", "vo"), ("-o", "o")):
            if rw.endswith(suf) and len(rw) > len(suf):
                stem = rw[: -len(suf)]
                suffix = mapped
                break
        stem = stem.replace("-", "")
        if not stem:
            return ""
        out = []
        if stem[0] in VOWELS:
            out.append(self.r1_map.get("?", "ʔ"))
        for ch in stem:
            m = self.r1_map.get(ch)
            if m is not None:
                out.append(m)
        out.append(suffix)
        return "".join(out)

    def en_word_to_ipa(self, word: str) -> str:
        low = word.lower()
        if low in self.en_tech:
            return self.en_tech[low]
        if word.isupper() and 2 <= len(word) <= 5:
            return "".join(LETTER_NAMES_EN.get(c.lower(), "") for c in word)
        return "".join(LETTER_NAMES_EN.get(c, "") for c in low if c in LETTER_NAMES_EN)

    def text_to_ipa(self, text: str, use_zero_g2p: bool = True) -> Tuple[str, bool]:
        norm = text.replace("،", ",").replace("؛", ";").replace("؟", "?").strip()
        end_punct = "."
        if norm and norm[-1] in ".!?,;:":
            end_punct = norm[-1]
            norm = norm[:-1].strip()

        parts = re.split(r"([,;:])", norm)
        ipa_chunks: List[str] = []
        all_zero = True
        for p in parts:
            p = p.strip()
            if not p:
                continue
            if p in ",;:":
                if ipa_chunks:
                    ipa_chunks[-1] = ipa_chunks[-1] + p
                continue
            # جداکردن انگلیسی و فارسی
            seg_ipa = []
            last = 0
            for m in EN_SPAN_RE.finditer(p):
                fa_part = p[last : m.start()].strip()
                if fa_part:
                    r1, z = self.fa_to_repr1(fa_part, use_zero_g2p=use_zero_g2p)
                    all_zero = all_zero and z
                    seg_ipa.append(" ".join(self.repr_word_to_leda_ipa(w) for w in r1.split()))
                seg_ipa.append(self.en_word_to_ipa(m.group(0)))
                last = m.end()
            tail = p[last:].strip()
            if tail:
                r1, z = self.fa_to_repr1(tail, use_zero_g2p=use_zero_g2p)
                all_zero = all_zero and z
                seg_ipa.append(" ".join(self.repr_word_to_leda_ipa(w) for w in r1.split()))
            ipa_chunks.append(" ".join(s for s in seg_ipa if s))

        body = " ".join(c for c in ipa_chunks if c).strip()
        if body and end_punct in self.id_map:
            body = f"{body}{end_punct}"
        return body, all_zero

    def ipa_to_ids(self, ipa: str) -> List[int]:
        pad = self.id_map.get("_", [0])
        ids: List[int] = []
        if "^" in self.id_map:
            ids.extend(self.id_map["^"])
            ids.extend(pad)
        i = 0
        n = len(ipa)
        while i < n:
            matched = False
            for k in self._sorted_phoneme_keys:
                if k in ("^", "$", "_"):
                    continue
                if ipa.startswith(k, i):
                    ids.extend(self.id_map[k])
                    ids.extend(pad)
                    i += len(k)
                    matched = True
                    break
            if not matched:
                i += 1
        if "$" in self.id_map:
            ids.extend(self.id_map["$"])
            ids.extend(pad)
        return ids

    def synthesize(self, text: str, use_zero_g2p: bool = True) -> dict:
        t0 = time.perf_counter()
        ipa, used_zero_g2p = self.text_to_ipa(text, use_zero_g2p=use_zero_g2p)
        t_g2p = (time.perf_counter() - t0) * 1000.0

        ids = self.ipa_to_ids(ipa)
        t1 = time.perf_counter()
        in_arr = np.array([ids], dtype=np.int64)
        len_arr = np.array([len(ids)], dtype=np.int64)
        scales = np.array([self.noise_scale, self.length_scale, self.noise_w], dtype=np.float32)
        feed = {"input": in_arr, "input_lengths": len_arr, "scales": scales}
        if "sid" in self.tts_inputs:
            feed["sid"] = np.array([0], dtype=np.int64)

        wav = self.tts_sess.run(None, feed)[0].squeeze().astype(np.float32)
        t_vits = (time.perf_counter() - t1) * 1000.0

        peak = float(np.max(np.abs(wav))) if wav.size else 0.0
        if peak > 1e-6:
            wav = wav * min(0.92 / peak, 1.0)
        audio_sec = float(wav.size) / float(self.sample_rate)
        total_ms = t_g2p + t_vits
        rtf = (total_ms / 1000.0) / audio_sec if audio_sec > 0 else 0.0
        return {
            "wav": wav,
            "sample_rate": self.sample_rate,
            "ipa": ipa,
            "num_ids": len(ids),
            "used_zero_g2p": used_zero_g2p,
            "g2p_ms": t_g2p,
            "vits_ms": t_vits,
            "total_ms": total_ms,
            "audio_sec": audio_sec,
            "rtf": rtf,
            "xrt": (1.0 / rtf) if rtf > 0 else 0.0,
        }

    @staticmethod
    def save_wav(path: Path, wav: np.ndarray, sample_rate: int):
        pcm16 = np.clip(wav * 32767.0, -32768, 32767).astype(np.int16)
        path.parent.mkdir(parents=True, exist_ok=True)
        with wave.open(str(path), "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(sample_rate)
            wf.writeframes(pcm16.tobytes())
