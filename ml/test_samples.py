from pathlib import Path

from ml.app import AnalyzeRequest, Detector, analyze, models

models.tr = Detector("ads2009/turkish-ai-text-detector-berturk-v11-gemini", 1, "BERTurk v11")
models.tr.warmup()
try:
    models.en = Detector("fakespot-ai/roberta-base-ai-text-detection-v1", 1, "RoBERTa · EN")
    models.en.warmup()
except Exception as exc:
    print("EN model failed:", exc)
    models.en = None

for path in sorted(Path("samples").glob("*.txt")):
    text = path.read_text(encoding="utf-8")
    out = analyze(AnalyzeRequest(text=text))
    print(f"\n=== {path.name} | {out.band} | {out.score:.4f} | {out.language} | "
          f"burst={out.signals.burstiness:.2f} suffix={out.signals.suffix_monotony:.2f} "
          f"trans={out.signals.transition_density:.2f}")
    for sentence in out.sentences:
        print(f"  {sentence.score:.3f}  {sentence.text[:88]}")
