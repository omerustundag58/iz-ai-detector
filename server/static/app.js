/* İz — AI metin triyajı · istemci mantığı (bağımlılıksız) */
(() => {
  'use strict';

  var API_URL = '/api/analyze';
  var MANIFEST_URL = '/samples/manifest.json';
  var SAMPLES_URL = '/samples/';
  var MIN_WORDS = 40;
  var MAX_WORDS = 1500;

  var BAND_LABEL = {
    likely_human: 'İnsan olası',
    uncertain: 'Belirsiz',
    likely_ai: 'AI olası'
  };

  /* renk çapaları: insan → belirsiz → ai */
  var C_HUMAN = [200, 245, 96];
  var C_UNC = [245, 184, 75];
  var C_AI = [255, 107, 87];

  var $ = function (id) { return document.getElementById(id); };

  var refs = {
    text: $('text'),
    wordCount: $('wordCount'),
    analyzeBtn: $('analyzeBtn'),
    clearBtn: $('clearBtn'),
    error: $('error'),
    samples: $('samples'),
    sampleChips: $('sampleChips'),
    resultsCard: $('resultsCard'),
    emptyState: $('emptyState'),
    loadingState: $('loadingState'),
    result: $('result'),
    bandPill: $('bandPill'),
    score: $('score'),
    gauge: $('gauge'),
    gaugePct: $('gaugePct'),
    sigStrip: $('sigStrip'),
    staleNote: $('staleNote'),
    reanalyzeBtn: $('reanalyzeBtn'),
    heatmap: $('heatmap'),
    sigBurstVal: $('sigBurstVal'), sigBurstBar: $('sigBurstBar'),
    sigSuffVal: $('sigSuffVal'), sigSuffBar: $('sigSuffBar'),
    sigTransVal: $('sigTransVal'), sigTransBar: $('sigTransBar'),
    modelBadge: $('modelBadge'),
    modelBrand: $('modelBrand'),
    langBadge: $('langBadge'),
    wordsBadge: $('wordsBadge'),
    timeBadge: $('timeBadge'),
    copyBtn: $('copyBtn'),
    disclaimer: $('disclaimer')
  };

  var state = { loading: false, chips: [], summary: '', resultText: '', stale: false };
  var rafId = null;

  /* ---------- yardımcılar ---------- */

  function fmt(n) {
    var v = Number(n);
    if (!isFinite(v)) v = 0;
    return v.toFixed(2);
  }

  function num(v, fallback) {
    var n = Number(v);
    return isFinite(n) ? n : fallback;
  }

  function clamp01(v) {
    return Math.max(0, Math.min(1, v));
  }

  function countWords(text) {
    return String(text).split(/\s+/).filter(Boolean).length;
  }

  function mix(a, b, t) {
    return [
      Math.round(a[0] + (b[0] - a[0]) * t),
      Math.round(a[1] + (b[1] - a[1]) * t),
      Math.round(a[2] + (b[2] - a[2]) * t)
    ];
  }

  /* skor → sürekli yeşil→kehribar→kızıl zemin tonu */
  function tint(score) {
    var s = clamp01(score);
    var rgb;
    if (s <= 0.40) {
      rgb = C_HUMAN;
    } else if (s <= 0.65) {
      rgb = mix(C_HUMAN, C_UNC, (s - 0.40) / 0.25);
    } else if (s <= 0.80) {
      rgb = mix(C_UNC, C_AI, (s - 0.65) / 0.15);
    } else {
      rgb = C_AI;
    }
    var a = 0.14 + 0.24 * s;
    return 'rgba(' + rgb[0] + ',' + rgb[1] + ',' + rgb[2] + ',' + a.toFixed(3) + ')';
  }

  function bandFromScore(score) {
    var s = clamp01(score);
    if (s < 0.40) return 'likely_human';
    if (s <= 0.65) return 'uncertain';
    return 'likely_ai';
  }

  function prefersReducedMotion() {
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  }

  function showError(msg) {
    refs.error.textContent = msg;
    refs.error.hidden = false;
  }

  function clearError() {
    refs.error.hidden = true;
    refs.error.textContent = '';
  }

  /* 422 "detail" alanı: dize, FastAPI doğrulama listesi ya da başka bir şey olabilir */
  function detailToText(detail) {
    if (typeof detail === 'string' && detail.trim()) return detail;
    if (Array.isArray(detail)) {
      var parts = detail.map(function (d) {
        if (typeof d === 'string') return d;
        if (d && typeof d.msg === 'string') return d.msg;
        return '';
      }).filter(Boolean);
      if (parts.length) return parts.join(' · ');
    }
    return '';
  }

  /* ---------- kelime sayacı ---------- */

  function updateCount() {
    var n = countWords(refs.text.value);
    refs.wordCount.textContent = String(n);
    refs.wordCount.parentElement.classList.toggle('over', n > MAX_WORDS);
    refs.wordCount.parentElement.classList.toggle('warn', n > 0 && n < MIN_WORDS);
    refs.clearBtn.disabled = state.loading || refs.text.value.length === 0;
  }

  /* ---------- örnek çipleri ---------- */

  function buildChips(entries) {
    refs.samples.hidden = false;
    entries.forEach(function (e) {
      var btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'chip';
      btn.textContent = e.title;
      if (typeof e.description === 'string' && e.description) {
        btn.title = e.description;
        btn.setAttribute('aria-label', e.title + ': ' + e.description);
      }
      btn.addEventListener('click', function () { loadSample(e.file, btn); });
      refs.sampleChips.appendChild(btn);
      state.chips.push(btn);
    });
  }

  function setChipsDisabled(disabled) {
    state.chips.forEach(function (b) { b.disabled = disabled; });
  }

  async function loadSample(file, btn) {
    if (state.loading || typeof file !== 'string') return;
    btn.disabled = true;
    btn.classList.add('is-loading');
    btn.setAttribute('aria-busy', 'true');
    try {
      var r = await fetch(SAMPLES_URL + encodeURIComponent(file));
      if (!r.ok) throw new Error('HTTP ' + r.status);
      var text = await r.text();
      refs.text.value = text;
      updateCount();
      clearError();
      resetResult();
      clearStale();
      refs.text.focus();
      refs.text.setSelectionRange(0, 0);
      refs.text.scrollTop = 0;
    } catch (e) {
      showError('Örnek yüklenemedi. Metni elle yapıştırabilirsiniz.');
    } finally {
      btn.disabled = false;
      btn.classList.remove('is-loading');
      btn.removeAttribute('aria-busy');
    }
  }

  async function loadManifest() {
    try {
      var r = await fetch(MANIFEST_URL);
      if (!r.ok) return; /* sessizce vazgeç: çip yok, çöküş yok */
      var m = await r.json();
      if (!Array.isArray(m)) return;
      var entries = m.filter(function (e) {
        return e && typeof e === 'object' &&
          typeof e.file === 'string' && e.file &&
          typeof e.title === 'string' && e.title;
      });
      if (entries.length) buildChips(entries);
    } catch (e) {
      /* manifest yoksa ya da bozuksa örnekler gösterilmez */
    }
  }

  /* ---------- yükleme durumu ---------- */

  function setLoading(on) {
    state.loading = on;
    refs.analyzeBtn.disabled = on;
    refs.analyzeBtn.classList.toggle('is-loading', on);
    refs.analyzeBtn.textContent = on ? 'İnceleniyor…' : 'Analiz Et';
    refs.analyzeBtn.setAttribute('aria-busy', on ? 'true' : 'false');
    refs.resultsCard.classList.toggle('scanning', on);
    refs.resultsCard.setAttribute('aria-busy', on ? 'true' : 'false');
    refs.text.readOnly = on;
    refs.clearBtn.disabled = on || refs.text.value.length === 0;
    setChipsDisabled(on);

    var resultVisible = !refs.result.hidden;
    refs.loadingState.hidden = !(on && !resultVisible);
    refs.emptyState.hidden = on || resultVisible;
  }

  /* ---------- skor + gauge animasyonu ---------- */

  function applyScore(v) {
    var s = clamp01(v);
    refs.score.textContent = fmt(s);
    refs.gauge.style.setProperty('--p', (s * 100).toFixed(2));
    refs.gaugePct.textContent = String(Math.round(s * 100));
  }

  function animateScore(target) {
    if (rafId !== null) {
      cancelAnimationFrame(rafId);
      rafId = null;
    }
    if (prefersReducedMotion()) {
      applyScore(target);
      return;
    }
    var t0 = performance.now();
    var dur = 750;
    var step = function (t) {
      var k = Math.min(1, (t - t0) / dur);
      var e = 1 - Math.pow(1 - k, 3); /* ease-out cubic */
      applyScore(target * e);
      if (k < 1) {
        rafId = requestAnimationFrame(step);
      } else {
        rafId = null;
      }
    };
    rafId = requestAnimationFrame(step);
  }

  /* ---------- sonuç gösterimi ---------- */

  function renderSignals(signals) {
    var sig = (signals && typeof signals === 'object') ? signals : {};
    var burst = clamp01(num(sig.burstiness, 0));
    var suff = clamp01(num(sig.suffix_monotony, 0));
    var trans = clamp01(num(sig.transition_density, 0));

    refs.sigBurstVal.textContent = fmt(burst);
    refs.sigSuffVal.textContent = fmt(suff);
    refs.sigTransVal.textContent = fmt(trans);

    var bars = [refs.sigBurstBar, refs.sigSuffBar, refs.sigTransBar];
    var widths = [burst, suff, trans];
    bars.forEach(function (b) { b.style.transition = 'none'; b.style.width = '0%'; });
    void refs.sigBurstBar.offsetWidth;

    if (prefersReducedMotion()) {
      bars.forEach(function (b, i) { b.style.width = (widths[i] * 100).toFixed(1) + '%'; });
    } else {
      bars.forEach(function (b) { b.style.transition = ''; });
      requestAnimationFrame(function () {
        bars.forEach(function (b, i) { b.style.width = (widths[i] * 100).toFixed(1) + '%'; });
      });
    }

    refs.sigStrip.textContent = 'çeşitlilik ' + fmt(burst) +
      ' · bitişler ' + fmt(suff) +
      ' · geçişler ' + fmt(trans);
    refs.sigStrip.hidden = false;
  }

  function renderHeatmap(sentences, docScore, sourceText) {
    var box = refs.heatmap;
    box.textContent = '';
    var list = Array.isArray(sentences)
      ? sentences.filter(function (s) {
          return s && typeof s.text === 'string' && s.text.trim().length > 0;
        })
      : [];
    if (!list.length && sourceText && sourceText.trim().length > 0) {
      list = [{ text: sourceText, score: docScore }];
    }
    list.forEach(function (s, i) {
      var sc = clamp01(num(s.score, docScore));
      var span = document.createElement('span');
      span.className = 'sent' + ((sc > 0.40 && sc <= 0.65) ? ' u' : '');
      span.textContent = s.text;
      span.title = 'AI: ' + fmt(sc);
      span.style.backgroundColor = tint(sc);
      span.style.setProperty('--i', String(Math.min(i, 28)));
      box.appendChild(span);

      var next = list[i + 1];
      if (!next) return;
      var p1 = typeof s.paragraph === 'number' ? s.paragraph : null;
      var p2 = typeof next.paragraph === 'number' ? next.paragraph : null;
      if (p1 !== null && p2 !== null && p1 !== p2) {
        box.appendChild(document.createElement('br'));
        box.appendChild(document.createElement('br'));
      } else {
        box.appendChild(document.createTextNode(' '));
      }
    });
  }

  function renderMeta(data) {
    var model = (typeof data.model === 'string' && data.model.trim()) ? data.model : 'BERTurk';
    refs.modelBadge.textContent = model;
    refs.modelBadge.title = 'model: ' + model;
    refs.modelBrand.textContent = 'yerel model · ' + (model.indexOf('RoBERTa') >= 0 ? 'RoBERTa' : 'BERTurk');

    var lang = (typeof data.language === 'string' && data.language.trim())
      ? data.language.trim().toUpperCase() : 'TR';
    refs.langBadge.textContent = 'dil ' + lang;

    var words = num(data.word_count, NaN);
    refs.wordsBadge.textContent = isFinite(words) ? (words + ' kelime') : '—';

    var ms = num(data.elapsed_ms, NaN);
    refs.timeBadge.textContent = isFinite(ms) ? (Math.round(ms) + ' ms') : '—';

    refs.disclaimer.textContent = (typeof data.disclaimer === 'string' && data.disclaimer.trim())
      ? data.disclaimer
      : 'Bu sonuç kanıt değil, triyajdır. Kısa metinlerde ve akademik yazıda yanılabilir; nihai kararı bir insan vermelidir.';
  }

  function buildSummary(data, bandLabel, score) {
    var sig = (data.signals && typeof data.signals === 'object') ? data.signals : {};
    state.summary = [
      'İz — triyaj raporu',
      'Bant: ' + bandLabel,
      'AI olasılığı: ' + fmt(score),
      'Sinyaller: cümle çeşitliliği ' + fmt(clamp01(num(sig.burstiness, 0))) +
        ' · kalıp bitişleri ' + fmt(clamp01(num(sig.suffix_monotony, 0))) +
        ' · geçiş kalıpları ' + fmt(clamp01(num(sig.transition_density, 0))),
      'Model: ' + (typeof data.model === 'string' && data.model ? data.model : 'BERTurk') +
        ' · Dil: ' + (typeof data.language === 'string' && data.language ? data.language.toUpperCase() : 'TR') +
        ' · Kelime: ' + (isFinite(num(data.word_count, NaN)) ? num(data.word_count, 0) : '—') +
        ' · Süre: ' + (isFinite(num(data.elapsed_ms, NaN)) ? Math.round(num(data.elapsed_ms, 0)) + ' ms' : '—'),
      (typeof data.disclaimer === 'string' && data.disclaimer.trim())
        ? data.disclaimer
        : 'Bu sonuç kanıt değil, triyajdır; nihai kararı bir insan vermelidir.'
    ].join('\n');
  }

  function clearStale() {
    state.stale = false;
    refs.staleNote.hidden = true;
    refs.resultsCard.classList.remove('is-stale');
  }

  function markStale() {
    if (state.loading || refs.result.hidden) return;
    if (refs.text.value === state.resultText) {
      if (state.stale) clearStale();
      return;
    }
    if (state.stale) return;
    state.stale = true;
    refs.staleNote.hidden = false;
    refs.resultsCard.classList.add('is-stale');
  }

  function resetResult() {
    if (rafId !== null) {
      cancelAnimationFrame(rafId);
      rafId = null;
    }
    refs.result.hidden = true;
    refs.emptyState.hidden = state.loading;
    refs.result.dataset.band = '';
    refs.resultsCard.removeAttribute('data-band');
    refs.score.textContent = '—';
    refs.gauge.style.setProperty('--p', '0');
    refs.gaugePct.textContent = '0';
    refs.sigStrip.hidden = true;
    refs.sigBurstVal.textContent = '0.00';
    refs.sigSuffVal.textContent = '0.00';
    refs.sigTransVal.textContent = '0.00';
    [refs.sigBurstBar, refs.sigSuffBar, refs.sigTransBar].forEach(function (b) {
      b.style.transition = 'none';
      b.style.width = '0%';
    });
    refs.copyBtn.textContent = 'Sonucu kopyala';
    refs.copyBtn.classList.remove('is-ok', 'is-fail');
    clearStale();
    state.summary = '';
    state.resultText = '';
  }

  function render(data, sourceText) {
    var d = (data && typeof data === 'object') ? data : {};

    var score = clamp01(num(d.score, 0.5));
    var band = (typeof d.band === 'string' && BAND_LABEL[d.band]) ? d.band : bandFromScore(score);

    refs.emptyState.hidden = true;
    refs.loadingState.hidden = true;
    refs.result.hidden = false;
    refs.result.dataset.band = band;
    refs.resultsCard.dataset.band = band;
    refs.bandPill.textContent = BAND_LABEL[band];
    state.resultText = sourceText;
    clearStale();

    if (!prefersReducedMotion() && refs.result.animate) {
      refs.result.animate(
        [{ opacity: 0, transform: 'translateY(10px)' }, { opacity: 1, transform: 'translateY(0)' }],
        { duration: 460, easing: 'cubic-bezier(0.2, 0.7, 0.2, 1)' }
      );
    }

    animateScore(score);
    renderHeatmap(d.sentences, score, sourceText);
    renderSignals(d.signals);
    renderMeta(d);
    buildSummary(d, BAND_LABEL[band], score);
  }

  /* ---------- analiz akışı ---------- */

  async function analyze() {
    if (state.loading) return;

    var text = refs.text.value; /* hata durumunda içerik korunur */
    var words = countWords(text);

    if (words < MIN_WORDS) {
      resetResult();
      showError('Metin çok kısa: en az ' + MIN_WORDS + ' kelime gerekli (şu an ' + words + ' kelime).');
      refs.text.focus();
      return;
    }
    if (words > MAX_WORDS) {
      resetResult();
      showError('Metin çok uzun: en fazla ' + MAX_WORDS + ' kelime (şu an ' + words + ' kelime). Lütfen kısaltıp tekrar deneyin.');
      return;
    }

    clearError();
    clearStale();
    setLoading(true);

    var resp;
    try {
      resp = await fetch(API_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ text: text })
      });
    } catch (e) {
      setLoading(false);
      resetResult();
      showError('Sunucuya ulaşılamadı. Yerel sunucunun çalıştığından emin olun.');
      return;
    }

    if (!resp.ok) {
      setLoading(false);
      resetResult();
      var msg = 'Analiz başarısız (HTTP ' + resp.status + ').';
      try {
        var j = await resp.json();
        var d = detailToText(j && j.detail);
        if (d) msg = d;
      } catch (e) {
        /* gövde JSON değilse genel mesaj kalır */
      }
      showError(msg);
      return;
    }

    var data;
    try {
      data = await resp.json();
    } catch (e) {
      setLoading(false);
      resetResult();
      showError('Sunucu yanıtı okunamadı (geçersiz JSON).');
      return;
    }

    setLoading(false);
    render(data, text);
    if (refs.text.value !== text) markStale();

    if (window.matchMedia('(max-width: 900px)').matches) {
      refs.resultsCard.scrollIntoView({
        block: 'start',
        behavior: prefersReducedMotion() ? 'auto' : 'smooth'
      });
    }
  }

  /* ---------- kopyala ---------- */

  async function copySummary() {
    if (!state.summary) return;
    var ok = false;
    try {
      await navigator.clipboard.writeText(state.summary);
      ok = true;
    } catch (e) {
      try {
        var ta = document.createElement('textarea');
        ta.value = state.summary;
        ta.setAttribute('readonly', '');
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        document.body.appendChild(ta);
        ta.select();
        ok = document.execCommand('copy');
        document.body.removeChild(ta);
      } catch (e2) {
        ok = false;
      }
    }
    refs.copyBtn.textContent = ok ? 'Kopyalandı' : 'Kopyalanamadı';
    refs.copyBtn.classList.remove('is-ok', 'is-fail');
    refs.copyBtn.classList.add(ok ? 'is-ok' : 'is-fail');
    window.setTimeout(function () {
      refs.copyBtn.textContent = 'Sonucu kopyala';
      refs.copyBtn.classList.remove('is-ok', 'is-fail');
    }, 1600);
  }

  /* ---------- bağlama ---------- */

  refs.analyzeBtn.addEventListener('click', analyze);
  refs.copyBtn.addEventListener('click', copySummary);
  refs.reanalyzeBtn.addEventListener('click', analyze);

  refs.clearBtn.addEventListener('click', function () {
    refs.text.value = '';
    updateCount();
    clearError();
    resetResult();
    refs.text.focus();
  });

  refs.text.addEventListener('input', function () {
    updateCount();
    if (!refs.error.hidden) clearError();
    markStale();
  });

  refs.text.addEventListener('keydown', function (e) {
    if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) {
      e.preventDefault();
      analyze();
    }
  });

  var how = document.querySelector('.how');
  if (how) {
    document.addEventListener('click', function (e) {
      if (how.open && !how.contains(e.target)) how.open = false;
    });
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && how.open) {
        how.open = false;
        var summary = how.querySelector('summary');
        if (summary) summary.focus();
      }
    });
  }

  updateCount();
  loadManifest();
})();
