#!/usr/bin/env python3
"""
Train the on-device metadata spam model and export it to LiteRT (.tflite).

!!! PLACEHOLDER MODEL !!!
There is no public, licence-clean labelled corpus of call metadata, so this script trains on
SYNTHETIC data drawn from a hand-specified generative prior (see `simulate`). The resulting
model encodes the same domain knowledge as the rule priors, smoothed — it is a wiring/shape
placeholder, NOT a production classifier. Replace `simulate()` with your own labelled,
on-device-collected (consented) features and retrain; the Kotlin side needs no change as long
as FEATURE_NAMES / FEATURE_VERSION match core/.../FeatureExtractor.kt.

Output:
  app/src/main/assets/spam_model.tflite        float32 in [1,14] -> float32 out [1,1] (p_spam)
  app/src/main/assets/spam_model.meta.json     feature contract + eval metrics
"""
import json, math, pathlib, sys
import numpy as np
import tensorflow as tf

FEATURE_VERSION = 1
FEATURE_NAMES = [
    "is_contact", "presentation_hidden", "stir_failed", "stir_passed", "stir_none",
    "short_code", "same_number_burst", "sequential_prefix_burst", "hour_sin", "hour_cos",
    "digit_entropy", "max_digit_run_ratio", "length_norm", "foreign_cc",
]
SEED = 7
OUT = pathlib.Path(__file__).resolve().parents[1] / "app/src/main/assets"


def simulate(n, rng):
    spam = rng.random(n) < 0.3
    X = np.zeros((n, len(FEATURE_NAMES)), dtype=np.float32)
    X[:, 0] = (~spam) & (rng.random(n) < 0.15)                       # contacts are never spam here
    X[:, 1] = np.where(spam, rng.random(n) < 0.18, rng.random(n) < 0.04)
    stir = rng.random(n)
    failed = np.where(spam, stir < 0.30, stir < 0.02)
    passed = ~failed & np.where(spam, rng.random(n) < 0.25, rng.random(n) < 0.65)
    X[:, 2], X[:, 3], X[:, 4] = failed, passed, ~(failed | passed)
    X[:, 5] = np.where(spam, rng.random(n) < 0.05, rng.random(n) < 0.03)
    X[:, 6] = np.clip(np.where(spam, rng.poisson(0.8, n), rng.poisson(0.2, n)), 0, 5) / 5
    X[:, 7] = np.where(spam, rng.random(n) < 0.22, rng.random(n) < 0.01)
    hour = np.where(spam, rng.normal(13, 3, n), rng.normal(15, 5, n)) % 24
    X[:, 8], X[:, 9] = np.sin(2 * math.pi * hour / 24), np.cos(2 * math.pi * hour / 24)
    X[:, 10] = np.clip(np.where(spam, rng.normal(0.86, 0.05, n), rng.normal(0.80, 0.08, n)), 0, 1)
    X[:, 11] = np.clip(np.where(spam, rng.normal(0.10, 0.03, n), rng.normal(0.16, 0.06, n)), 0, 1)
    X[:, 12] = np.clip(rng.normal(0.8, 0.05, n), 0, 1)
    X[:, 13] = np.where(spam, rng.random(n) < 0.20, rng.random(n) < 0.06)
    flip = rng.random(n) < 0.03                                        # label noise
    y = (spam ^ flip).astype(np.float32)
    return X, y


def auc(y, p):
    order = np.argsort(p); y = y[order]
    pos = y.sum(); neg = len(y) - pos
    ranks = np.arange(1, len(y) + 1)
    return float((ranks[y == 1].sum() - pos * (pos + 1) / 2) / (pos * neg))


def main():
    rng = np.random.default_rng(SEED); tf.random.set_seed(SEED)
    Xtr, ytr = simulate(60_000, rng); Xte, yte = simulate(15_000, rng)
    inp = tf.keras.Input(shape=(len(FEATURE_NAMES),), name="features")
    h = tf.keras.layers.Dense(16, activation="relu")(inp)
    out = tf.keras.layers.Dense(1, activation="sigmoid", name="p_spam")(h)
    model = tf.keras.Model(inp, out)
    model.compile(optimizer=tf.keras.optimizers.Adam(1e-2), loss="binary_crossentropy")
    model.fit(Xtr, ytr, epochs=8, batch_size=512, verbose=0, validation_split=0.1)
    p = model.predict(Xte, verbose=0).ravel()
    metrics = {"synthetic_test_auc": round(auc(yte, p), 4), "synthetic_test_logloss":
               round(float(-np.mean(yte * np.log(p + 1e-7) + (1 - yte) * np.log(1 - p + 1e-7))), 4)}

    export_dir = pathlib.Path("/tmp/altercall_spam_savedmodel")
    model.export(str(export_dir), format="tf_saved_model",
                 input_signature=[tf.TensorSpec([1, len(FEATURE_NAMES)], tf.float32, name="features")])

    def convert(quantize):
        conv = tf.lite.TFLiteConverter.from_saved_model(str(export_dir))
        if quantize:
            conv.optimizations = [tf.lite.Optimize.DEFAULT]            # dynamic-range int8 weights
        return conv.convert()

    def parity(tfl):
        interp = tf.lite.Interpreter(model_content=tfl); interp.allocate_tensors()
        i, o = interp.get_input_details()[0], interp.get_output_details()[0]
        lite = []
        for row in Xte[:2000]:
            interp.set_tensor(i["index"], row[None, :]); interp.invoke(); lite.append(interp.get_tensor(o["index"])[0, 0])
        d = float(np.max(np.abs(np.array(lite) - p[:2000])))
        return d if np.isfinite(d) else float("inf")

    # Prefer int8 dynamic-range weights; fall back to float32 if quantisation breaks parity
    # (at 14x16 params the size win is negligible anyway).
    tfl, quant = convert(True), "dynamic_range_int8"
    diff = parity(tfl)
    if diff > 0.02:
        print(f"quantized parity failed (max diff {diff}); exporting float32", file=sys.stderr)
        tfl, quant = convert(False), "float32"
        diff = parity(tfl)
    assert diff <= 0.02, f"TFLite/Keras parity failure: {diff}"
    metrics["tflite_vs_keras_max_abs_diff"] = round(diff, 5)
    metrics["quantization"] = quant
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "spam_model.tflite").write_bytes(tfl)

    meta = {"feature_version": FEATURE_VERSION, "features": FEATURE_NAMES, "input_shape": [1, len(FEATURE_NAMES)],
            "output": "p_spam float32 [1,1]", "training_data": "SYNTHETIC placeholder (tools/train_spam_model.py)",
            "size_bytes": len(tfl), **metrics}
    (OUT / "spam_model.meta.json").write_text(json.dumps(meta, indent=2))
    print(json.dumps(meta, indent=2))


if __name__ == "__main__":
    sys.exit(main())
