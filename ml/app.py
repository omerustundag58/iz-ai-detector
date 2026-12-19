"""Local AI-text detector inference service.

Rust (Axum) proxies /api/analyze here. This service loads a Hugging Face
sequence-classification model once at startup and scores a document plus each
of its sentences. It is intentionally a demo: the output is a triage signal,
not proof.
"""

from __future__ import annotations

import math
import os
import re
import time
from contextlib import asynccontextmanager
from typing import Literal

import torch
import torch.nn.functional as F
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel
from transformers import AutoConfig, AutoModelForSequenceClassification, AutoTokenizer

MODEL_ID = os.getenv(
    "MODEL_ID", "ads2009/turkish-ai-text-detector-berturk-v11-gemini"
)
EN_MODEL_ID = os.getenv("EN_MODEL_ID", "fakespot-ai/roberta-base-ai-text-detection-v1")
MIN_WORDS = int(os.getenv("MIN_WORDS", "40"))
MAX_WORDS = int(os.getenv("MAX_WORDS", "1500"))
BATCH_SIZE = int(os.getenv("BATCH_SIZE", "16"))
MAX_TOKENS = int(os.getenv("MAX_TOKENS", "512"))
TORCH_THREADS = int(os.getenv("TORCH_THREADS", str(min(8, os.cpu_count() or 4))))
AI_LABEL_INDEX = int(os.getenv("AI_LABEL_INDEX", "1"))
EN_AI_LABEL_INDEX = int(os.getenv("EN_AI_LABEL_INDEX", "1"))

DISCLAIMER = (
    "Bu sonuç kanıt değil, triyajdır. Kısa metinlerde, akademik yazıda ve "
    "yeniden yazılmış (paraphrase) metinlerde yanılabilir; nihai kararı bir "
    "insan vermelidir."
)

SENTENCE_SPLIT = re.compile(r"(?<=[.!?…])\s+|\n+")
WORD_RE = re.compile(r"\S+")
TURKISH_CHARS = set("çğıöşüÇĞİÖŞÜ")
TR_STOPWORDS = {
    "ve", "bir", "bu", "için", "ile", "da", "de", "ama", "çok", "daha",
    "gibi", "olarak", "olan", "var", "yok", "ben", "sen", "biz", "siz",
    "değil", "ne", "ki", "mi", "mı", "mu", "mü", "her", "sonra", "kadar",
}
TRANSITION_PHRASES = [
    "ancak", "ayrıca", "bununla birlikte", "dolayısıyla", "sonuç olarak",
    "öte yandan", "bu bağlamda", "günümüzde", "özellikle", "buna ek olarak",
    "bu doğrultuda", "her şeyden önce", "diğer taraftan", "buna karşın",
    "moreover", "furthermore", "in conclusion", "additionally", "however",
    "therefore", "overall", "crucially", "in today's world",
]
TRANSITION_RE = re.compile(
    "|".join(re.escape(p) for p in TRANSITION_PHRASES), re.IGNORECASE
)
COPULA_RE = re.compile(
    r"(dır|dir|dur|dür|tır|tir|tur|tür|maktadır|mektedir)\.?$", re.IGNORECASE
)


def word_count(text: str) -> int:
    return len(WORD_RE.findall(text))


def detect_language(text: str) -> str:
    lowered = text.lower()
    words = re.findall(r"[a-zçğıöşü]+", lowered)
    if not words:
        return "tr"
    tr_char_hits = sum(1 for ch in text if ch in TURKISH_CHARS)
    tr_word_hits = sum(1 for w in words if w in TR_STOPWORDS)
    if tr_char_hits >= 2 or tr_word_hits / len(words) >= 0.08:
        return "tr"
    return "en"


def split_sentences(text: str) -> list[str]:
    cleaned = re.sub(r"[ \t]+", " ", text.replace("\r\n", "\n")).strip()
    parts = [p.strip() for p in SENTENCE_SPLIT.split(cleaned) if p.strip()]
    # Drop punctuation-only fragments.
    return [p for p in parts if re.search(r"\w", p)]


def split_paragraphs(text: str) -> list[str]:
    parts = [p.strip() for p in re.split(r"\n\s*\n+", text.strip()) if p.strip()]
    return parts or [text.strip()]


def band_for(score: float) -> Literal["likely_human", "uncertain", "likely_ai"]:
    if score < 0.40:
        return "likely_human"
    if score <= 0.65:
        return "uncertain"
    return "likely_ai"


class Detector:
    def __init__(self, model_id: str, ai_index: int, label: str) -> None:
        self.model_id = model_id
        self.label = label
        self.ai_index = ai_index
        config = AutoConfig.from_pretrained(model_id)
        self.num_labels = int(getattr(config, "num_labels", 2))
        if self.num_labels < 2:
            raise ValueError(
                f"{model_id} has {self.num_labels} labels; a 2-class model is required"
            )
        self.tokenizer = AutoTokenizer.from_pretrained(model_id)
        self.model = AutoModelForSequenceClassification.from_pretrained(model_id)
        self.model.eval()
        if self.ai_index >= self.num_labels:
            raise ValueError(
                f"AI_LABEL_INDEX={self.ai_index} out of range for {self.num_labels} labels"
            )
        print(
            f"[model] loaded {model_id} labels={self.num_labels} "
            f"ai_index={self.ai_index} id2label={getattr(config, 'id2label', None)}",
            flush=True,
        )

    @torch.inference_mode()
    def predict(self, texts: list[str]) -> list[float]:
        if not texts:
            return []
        encoded = self.tokenizer(
            texts,
            return_tensors="pt",
            truncation=True,
            max_length=MAX_TOKENS,
            padding=True,
        )
        logits = self.model(**encoded).logits
        probs = F.softmax(logits, dim=-1)
        return [float(x) for x in probs[:, self.ai_index].tolist()]

    def warmup(self) -> None:
        self.predict(["Bu, modelin hazır olduğunu doğrulamak için kısa bir cümledir."])


class Models:
    tr: Detector | None = None
    en: Detector | None = None


models = Models()


@asynccontextmanager
async def lifespan(_: FastAPI):
    torch.set_num_threads(TORCH_THREADS)
    print(f"[startup] torch threads={TORCH_THREADS}", flush=True)
    models.tr = Detector(MODEL_ID, AI_LABEL_INDEX, "BERTurk v11")
    models.tr.warmup()
    if EN_MODEL_ID:
        try:
            models.en = Detector(EN_MODEL_ID, EN_AI_LABEL_INDEX, "RoBERTa · EN")
            models.en.warmup()
        except Exception as exc:  # optional model must never block the demo
            print(f"[startup] English model unavailable: {exc}", flush=True)
            models.en = None
    print("[startup] ready", flush=True)
    yield


app = FastAPI(title="AI Text Detector", version="0.1.0", lifespan=lifespan)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


class AnalyzeRequest(BaseModel):
    text: str = ""


class SentenceScore(BaseModel):
    text: str
    score: float
    words: int
    paragraph: int = 0


class Signals(BaseModel):
    burstiness: float
    suffix_monotony: float
    transition_density: float


class AnalyzeResponse(BaseModel):
    band: Literal["likely_human", "uncertain", "likely_ai"]
    score: float
    sentences: list[SentenceScore]
    signals: Signals
    model: str
    model_id: str
    language: str
    word_count: int
    elapsed_ms: int
    disclaimer: str


def compute_signals(text: str, sentences: list[str]) -> Signals:
    lengths = [word_count(s) for s in sentences] or [0]
    mean_len = sum(lengths) / len(lengths)
    if mean_len > 0:
        variance = sum((n - mean_len) ** 2 for n in lengths) / len(lengths)
        cv = math.sqrt(variance) / mean_len
    else:
        cv = 0.0
    burstiness = max(0.0, min(1.0, cv / 0.9))

    copula_hits = sum(1 for s in sentences if COPULA_RE.search(s.strip()))
    suffix_monotony = copula_hits / len(sentences) if sentences else 0.0

    total_words = max(1, word_count(text))
    transition_hits = len(TRANSITION_RE.findall(text))
    density_per_100 = transition_hits / total_words * 100
    transition_density = max(0.0, min(1.0, density_per_100 / 4.0))

    return Signals(
        burstiness=round(burstiness, 3),
        suffix_monotony=round(min(1.0, suffix_monotony), 3),
        transition_density=round(transition_density, 3),
    )


def score_sentences(detector: Detector, sentences: list[str]) -> list[float]:
    # Sort by length to reduce padding, then restore original order.
    order = sorted(range(len(sentences)), key=lambda i: len(sentences[i]))
    scores = [0.0] * len(sentences)
    for start in range(0, len(order), BATCH_SIZE):
        indices = order[start : start + BATCH_SIZE]
        batch = [sentences[i] for i in indices]
        preds = detector.predict(batch)
        for i, pred in zip(indices, preds):
            scores[i] = pred
    return scores


def score_paragraph(detector: Detector, sentences: list[str]) -> float:
    """Score a paragraph as a document, chunking very long paragraphs."""
    chunks: list[str] = []
    current: list[str] = []
    current_words = 0
    for sentence in sentences:
        words = word_count(sentence)
        if current and current_words + words > 350:
            chunks.append(" ".join(current))
            current = []
            current_words = 0
        current.append(sentence)
        current_words += words
    if current:
        chunks.append(" ".join(current))
    if not chunks:
        return 0.5
    preds = detector.predict(chunks)
    weights = [max(1, word_count(chunk)) for chunk in chunks]
    return sum(p * w for p, w in zip(preds, weights)) / sum(weights)


@app.get("/health")
def health():
    return {
        "status": "ok" if models.tr is not None else "loading",
        "model": models.tr.model_id if models.tr else None,
        "english_model": models.en.model_id if models.en else None,
    }


@app.post("/analyze", response_model=AnalyzeResponse)
def analyze(req: AnalyzeRequest) -> AnalyzeResponse:
    started = time.perf_counter()
    text = (req.text or "").strip()
    if not text:
        raise HTTPException(status_code=422, detail="Analiz için bir metin yapıştırın.")
    count = word_count(text)
    if count < MIN_WORDS:
        raise HTTPException(
            status_code=422,
            detail=f"Metin çok kısa: {count} kelime. En az {MIN_WORDS} kelime gerekli.",
        )
    if count > MAX_WORDS:
        raise HTTPException(
            status_code=422,
            detail=f"Metin çok uzun: {count} kelime. En fazla {MAX_WORDS} kelime.",
        )
    if models.tr is None:
        raise HTTPException(status_code=503, detail="Model henüz yüklenmedi.")

    language = detect_language(text)
    detector = models.tr
    if language == "en" and models.en is not None:
        detector = models.en

    paragraphs = split_paragraphs(text)
    all_sentences: list[str] = []
    all_sentence_scores: list[float] = []
    all_paragraphs: list[int] = []
    para_scores: list[float] = []
    para_weights: list[int] = []

    for para_idx, paragraph in enumerate(paragraphs):
        sentences = split_sentences(paragraph)
        if not sentences:
            continue
        para_score = score_paragraph(detector, sentences)
        raw_scores = score_sentences(detector, sentences)
        weights = [max(1, word_count(s)) for s in sentences]
        mean_raw = sum(r * w for r, w in zip(raw_scores, weights)) / sum(weights)

        # Center each sentence on its paragraph's document-level score while
        # preserving the model's relative sentence signal. Short sentences are
        # shrunk toward the paragraph score because they are noisy alone.
        for sentence, raw, words in zip(sentences, raw_scores, weights):
            reliability = min(1.0, words / 12.0)
            adjusted = para_score + (raw - mean_raw) * reliability
            all_sentences.append(sentence)
            all_sentence_scores.append(max(0.0, min(1.0, adjusted)))
            all_paragraphs.append(para_idx)

        para_scores.append(para_score)
        para_weights.append(sum(weights))

    if not all_sentences:
        raise HTTPException(status_code=422, detail="Anlamlı bir cümle bulunamadı.")

    sentences = all_sentences
    sentence_scores = all_sentence_scores
    doc_score = sum(s * w for s, w in zip(para_scores, para_weights)) / sum(para_weights)
    doc_score = max(0.0, min(1.0, doc_score))

    elapsed_ms = int((time.perf_counter() - started) * 1000)
    return AnalyzeResponse(
        band=band_for(doc_score),
        score=round(doc_score, 4),
        sentences=[
            SentenceScore(text=s, score=round(sc, 4), words=word_count(s), paragraph=p)
            for s, sc, p in zip(sentences, sentence_scores, all_paragraphs)
        ],
        signals=compute_signals(text, sentences),
        model=detector.label,
        model_id=detector.model_id,
        language=language,
        word_count=count,
        elapsed_ms=elapsed_ms,
        disclaimer=DISCLAIMER,
    )
