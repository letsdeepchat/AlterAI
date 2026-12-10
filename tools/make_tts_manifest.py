#!/usr/bin/env python3
"""Write manifest.json (SHA-256 per file + speaker map) for an extracted sherpa-onnx TTS model.

Usage: make_tts_manifest.py <model_dir> <family: kokoro|piper> <name>

TtsModelStore refuses to load a model whose files don't match this manifest, so a truncated
copy or a tampered voices.bin falls back to Piper / the system voice instead of crashing.
"""
import hashlib, json, os, sys

# Speaker index → name. Kokoro v1.0 orders voices alphabetically; v0.19 ships 11 English voices.
# Verify against https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/kokoro.html when bumping.
KOKORO_V1_0 = ["af_alloy", "af_aoede", "af_bella", "af_heart", "af_jessica", "af_kore", "af_nicole", "af_nova",
               "af_river", "af_sarah", "af_sky", "am_adam", "am_echo", "am_eric", "am_fenrir", "am_liam",
               "am_michael", "am_onyx", "am_puck", "am_santa", "bf_alice", "bf_emma", "bf_isabella", "bf_lily",
               "bm_daniel", "bm_fable", "bm_george", "bm_lewis"]
KOKORO_V0_19 = ["af", "af_bella", "af_nicole", "af_sarah", "af_sky", "am_adam", "am_michael",
                "bf_emma", "bf_isabella", "bm_george", "bm_lewis"]


# Piper multi-speaker models: which speaker stands in for each Rules › Voice style chip when Piper is
# the engine in use (Kokoro too slow, low memory, or the Piper chip). Same accent and gender as the
# chip; "speed" pace-matches the speaker to Kokoro (measured: duration of one test sentence vs Kokoro's
# 5.3 s at speed 1.0, noise 0.333). Speaker ids are VCTK's; genders were checked by median pitch.
VCTK_VOICE_MAP = {
    "af_heart":    ("p300", 0.88, "American female"),
    "af_bella":    ("p310", 0.87, "American female, brighter"),
    "af_nicole":   ("p294", 0.85, "American female, lower and calmer"),
    "af_sarah":    ("p333", 0.83, "American female"),
    "am_michael":  ("p311", 0.82, "American male"),
    "am_adam":     ("p334", 0.72, "American male, deeper"),
    "bf_emma":     ("p228", 0.94, "English female (Southern England)"),
    "bf_isabella": ("p225", 0.82, "English female (Southern England)"),
    "bm_george":   ("p232", 0.74, "English male (Southern England)"),
    "bm_lewis":    ("p254", 0.78, "English male (Surrey), deeper"),
    "default":     ("p361", 0.77, "American female"),
}
VOICE_MAPS = {"vits-piper-en_GB-vctk-medium": VCTK_VOICE_MAP}


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def first(root, *cands):
    for c in cands:
        if os.path.exists(os.path.join(root, c)):
            return c
    return None


def main(root, family, name):
    files = []
    for d, _, fs in os.walk(root):
        for f in sorted(fs):
            if f == "manifest.json" or f.startswith("."):
                continue
            p = os.path.join(d, f)
            rel = os.path.relpath(p, root).replace(os.sep, "/")
            files.append({"path": rel, "size": os.path.getsize(p), "sha256": sha256(p)})
    files.sort(key=lambda e: e["path"])
    onnx = [e["path"] for e in files if e["path"].endswith(".onnx") and "/" not in e["path"]]
    model = next((p for p in onnx if "int8" in p), None) or next((p for p in onnx if p == "model.onnx"), None) or onnx[0]

    m = {"format": 1, "family": family, "name": name, "model": model, "tokens": "tokens.txt",
         "data_dir": "espeak-ng-data", "files": files}
    if family == "kokoro":
        m["voices"] = "voices.bin"
        lex = [p for p in ("lexicon-us-en.txt", "lexicon-gb-en.txt", "lexicon-zh.txt") if os.path.exists(os.path.join(root, p))]
        if lex:
            m["lexicon"] = lex
        if os.path.isdir(os.path.join(root, "dict")):
            m["dict_dir"] = "dict"
        fsts = [p for p in ("date-zh.fst", "phone-zh.fst", "number-zh.fst") if os.path.exists(os.path.join(root, p))]
        if fsts:
            m["rule_fsts"] = fsts
        names = KOKORO_V0_19 if "v0_19" in name else KOKORO_V1_0
        m["speakers"] = {n: i for i, n in enumerate(names)}
    else:
        card = next((os.path.join(root, e["path"]) for e in files if e["path"].endswith(".onnx.json")), None)
        cfg = json.load(open(card)) if card else {}
        ids = cfg.get("speaker_id_map") or {}
        m["speakers"] = ids or {"default": 0}
        inference = cfg.get("inference") or {}
        if ids:  # multi-speaker cards carry Piper's tuned sampling noise; one-speaker defaults stay sherpa's
            m["vits"] = {"noise_scale": inference.get("noise_scale", 0.667), "noise_scale_w": inference.get("noise_w", 0.8)}
        vm = VOICE_MAPS.get(name)
        if vm:
            missing = [spk for spk, _, _ in vm.values() if spk not in ids]
            if missing:
                sys.exit(f"{name}: voice map names speakers the model lacks: {missing}")
            m["voice_map"] = {chip: {"sid": ids[spk], "speed": speed, "label": f"VCTK {spk} · {desc}"}
                              for chip, (spk, speed, desc) in vm.items()}

    with open(os.path.join(root, "manifest.json"), "w") as f:
        json.dump(m, f, indent=1)
    total = sum(e["size"] for e in files)
    print(f"{name}: {len(files)} files, {total / 1e6:.1f} MB, model={model}")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
