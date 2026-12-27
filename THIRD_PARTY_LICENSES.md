# Third-Party Licenses & Open-Source Notices

This file documents the third-party open-source software, models, lexicons, and engineering references used in **RavyarTTS (v3.0.0)** along with their respective licenses and attributions.

---

## Summary Table

| Component | Author / Maintainer | Usage in RavyarTTS | License |
|---|---|---|---|
| **eSpeak NG** | eSpeak NG Contributors | Base Persian pronunciation rules & dictionary format | GNU GPL v3.0 |
| **Persian Exception Lexicon & Emoji Dictionary** | Shadyar Khodayari / eSpeak NG | `app/src/main/assets/fa_lexicon.tsv`, `app/src/main/assets/fa_emoji.tsv` | GNU GPL v3.0 |
| **Mana TTS** | Mahta Fetrat & Contributors (Mana TTS Project) | Open Persian TTS dataset/model reference & lineage | CC BY 4.0 / MIT *(see upstream repo)* |
| **Persian G2P (ByT5)** | Mahdi Allahyari / OncillaAI (Base: Google ByT5) | `g2p_encoder.onnx`, `g2p_decoder.onnx` (Persian G2P & ezafe prediction) | Apache-2.0 (Code/Base) / CC BY 4.0 (Weights) |
| **ONNX Runtime** | Microsoft Corporation | Offline ONNX inference runtime (`arm64-v8a`, `armeabi-v7a`, CPU) | MIT License |
| **Sonic** | Bill Cox (`waywardgeek`) | Real-time speech speed & pitch scaling | Apache License 2.0 |
| **Piper / VITS** | Rhasspy / OHF-Voice & Jaehyeon Kim | VITS neural TTS architecture & phoneme config schema | MIT License |
| **Ailin-TTS** | `seros66` & Contributors | `en_tech_lexicon.tsv`, Persian diacritic resolver & Zero-G2P routing concepts | GNU GPL v3.0 *(see upstream repo)* |
| **Pokka (`pokka-ava`)** | `Hashemian01` & Contributors | Single-newline paragraph collapsing & PCM-16 buffer alignment ideas | Open Source *(see upstream repo)* |

---

## Detailed Component Notices

### 1. eSpeak NG
- **Project:** https://github.com/espeak-ng/espeak-ng
- **License:** GNU General Public License v3.0 (`GPL-3.0-or-later`)
- **Usage:** Provides the foundational Persian dictionary data (`fa_list` / `fa_emoji`) and IPA conventions adapted for offline Persian phonemization.
- **Full License Text:** https://www.gnu.org/licenses/gpl-3.0.en.html

### 2. Persian Exception Lexicon & Emoji Dictionary (Shadyar Khodayari)
- **Author:** Shadyar Khodayari (via eSpeak NG Persian dictionary contributions)
- **Source:** https://github.com/espeak-ng/espeak-ng/tree/master/dictsource
- **License:** GNU General Public License v3.0 (`GPL-3.0`)
- **Files Included:**
  - `app/src/main/assets/fa_lexicon.tsv` (15,630 Persian word-to-phoneme exception entries)
  - `app/src/main/assets/fa_emoji.tsv` (2,200+ Persian emoji verbalization entries)

### 3. Mana TTS
- **Project:** https://github.com/MahtaFetrat/ManaTTS-Persian-Tacotron2-Model
- **License:** Creative Commons Attribution 4.0 International (`CC BY 4.0`) / MIT *(per upstream repository terms)*
- **Usage:** Open-source Persian speech synthesis research, voice modeling foundation, and IPA/prosody compatibility (`mana` phoneme style support in `TtsEngine.kt`).
- **Full License Reference:** https://creativecommons.org/licenses/by/4.0/

### 4. Persian G2P (Mahdi Allahyari / OncillaAI)
- **Author / Project:** Mahdi Allahyari / OncillaAI — https://huggingface.co/OncillaAI
- **Base Architecture:** Google ByT5 (`Apache-2.0`)
- **License:** `CC BY 4.0` (Model weights) / `Apache-2.0` (Code & base architecture)
- **Files Included:** `app/src/main/assets/g2p_encoder.onnx`, `app/src/main/assets/g2p_decoder.onnx`

### 5. ONNX Runtime
- **Copyright:** Copyright (c) Microsoft Corporation. All rights reserved.
- **Project:** https://github.com/microsoft/onnxruntime
- **License:** MIT License (https://opensource.org/licenses/MIT)

> Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions: The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED.

### 6. Sonic (Speech Speed & Pitch Library)
- **Copyright:** Copyright (c) 2010–2024 Bill Cox
- **Project:** https://github.com/waywardgeek/sonic
- **License:** Apache License, Version 2.0 (https://www.apache.org/licenses/LICENSE-2.0)

> Licensed under the Apache License, Version 2.0; you may not use this file except in compliance with the License. Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND.

### 7. Piper / VITS Architecture
- **Projects:** https://github.com/rhasspy/piper (`MIT License`) & https://github.com/jaywalnut310/vits (`MIT License`)
- **Usage:** Neural acoustic model format (`fa_IR-leda-bilingual.onnx`) and JSON phoneme ID mapping convention (`leda_config.json`).

### 8. Open-Source Community References (Ailin-TTS & Pokka)
- **Ailin-TTS:** https://github.com/seros66/Ailin-TTS — Curated English mobile/screen-reader IPA entries adapted into `app/src/main/assets/en_tech_lexicon.tsv`, Persian diacritic resolution algorithm, and tiered Zero-G2P span routing strategy.
- **Pokka (`pokka-ava`):** https://github.com/Hashemian01/pokka-ava — Single-newline normalization for pasted Persian paragraphs and even-byte PCM-16 TTS callback buffer alignment.

---

*If you are a maintainer of any listed project and would like an attribution detail, link, or license notice updated, please open an issue in this repository.*
