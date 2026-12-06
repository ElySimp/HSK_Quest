/* ============================================================================
   MaoCAT (HSK Quest) Interactive ML Presentation Canvas & Accessibility Engine
   Compatible with python -m http.server 8000 and local file:// opening.
   ============================================================================ */

(function () {
  "use strict";

  const DATA = window.PRESENTATION_DATA;
  const reducedMotion = Boolean(
    window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches
  );

  const state = {
    lang: "id",
    theme: "dark",
    showTech: false,
    slideIdx: 0,
    stepIdx: 0,
    playing: !reducedMotion,
    notesOpen: true,
    lastStepSwitchMs: performance.now(),
    stepAutoMs: 4800,
    /* Slide 1 sensor focus filter */
    overviewFocus: "all",
    /* Slide 2 writing canvas state */
    drawPreset: "好",
    cornerSim: false,
    userStrokes: [],
    isDrawing: false,
    /* Slide 3 & 4 speech tone & voice height simulation */
    tonePreset: "t3",
    voiceMode: "compare",
    /* Slide 4 interactive 2D score probe coordinates */
    probeX: 84,
    probeY: 86,
    isDraggingProbe: false,
    /* Slide 5 CAT learner simulator controls */
    theta: 0.2,
    elapsedHours: 24,
    /* Slide 6 alternative comparison state */
    whyDomain: "hanzi",
    whySelectedId: "ours_mnet"
  };

  /* --------------------------------------------------------------------------
     1. THEME PALETTE RESOLVER (WCAG AA VERIFIED IN DARK & LIGHT MODES)
     -------------------------------------------------------------------------- */
  function getPalette() {
    if (state.theme === "light") {
      return {
        bg: "#fcfbf7",
        surface: "#ffffff",
        surfaceElev: "#efeae0",
        text: "#161820",
        muted: "#4e5262",
        border: "#737788",
        borderSoft: "#d9d2c5",
        gold: "#7a5918",
        jade: "#196a52",
        crimson: "#a82e2b",
        crimsonFill: "#b83b38",
        onAccent: "#ffffff",
        tintGold: "rgba(122, 89, 24, 0.11)",
        tintJade: "rgba(25, 106, 82, 0.11)",
        tintCrimson: "rgba(184, 59, 56, 0.12)",
        grid: "rgba(78, 82, 98, 0.18)",
        ink: "#161820"
      };
    }
    return {
      bg: "#121319",
      surface: "#181920",
      surfaceElev: "#21232d",
      text: "#f2f3f7",
      muted: "#b2b6c4",
      border: "#6b7088",
      borderSoft: "#2d303e",
      gold: "#d4af6a",
      jade: "#5fbf9f",
      crimson: "#f0807c",
      crimsonFill: "#b83b38",
      onAccent: "#101116",
      tintGold: "rgba(212, 175, 106, 0.16)",
      tintJade: "rgba(95, 191, 159, 0.16)",
      tintCrimson: "rgba(184, 59, 56, 0.20)",
      grid: "rgba(178, 182, 196, 0.18)",
      ink: "#d4af6a"
    };
  }

  /* --------------------------------------------------------------------------
     2. TOP NAVIGATION, LANGUAGE, THEME, DEPTH & ACCESSIBILITY SYNC
     -------------------------------------------------------------------------- */
  function renderTopControls() {
    const t = DATA.ui[state.lang];
    document.documentElement.lang = state.lang === "zh" ? "zh-CN" : state.lang;
    document.documentElement.dataset.theme = state.theme;

    document.getElementById("brand-subtitle").textContent = t.brandSub;
    document.getElementById("notes-label").textContent = t.notesLabel;
    document.getElementById("footer-keys").textContent = t.keys;
    document.getElementById("footer-source").textContent = t.sourceFooter;

    const btnPlay = document.getElementById("btn-play");
    btnPlay.textContent = state.playing ? t.pause : t.play;
    btnPlay.setAttribute("aria-pressed", String(state.playing));

    document.getElementById("btn-prev-step").textContent = t.prevStep;
    document.getElementById("btn-next-step").textContent = t.nextStep;

    const btnDepth = document.getElementById("btn-depth");
    btnDepth.textContent = state.showTech ? t.depthTech : t.depthAwam;
    btnDepth.classList.toggle("active-toggle", state.showTech);
    btnDepth.setAttribute("aria-pressed", String(state.showTech));

    const btnTheme = document.getElementById("btn-theme");
    btnTheme.textContent = state.theme === "dark" ? t.themeDark : t.themeLight;
    btnTheme.setAttribute("aria-pressed", String(state.theme === "dark"));

    const btnNotes = document.getElementById("btn-notes");
    btnNotes.textContent = t.notesBtn;
    btnNotes.classList.toggle("active-toggle", state.notesOpen);
    btnNotes.setAttribute("aria-pressed", String(state.notesOpen));

    document.querySelectorAll(".seg-btn").forEach(btn => {
      const isAct = btn.dataset.lang === state.lang;
      btn.classList.toggle("active", isAct);
      btn.setAttribute("aria-pressed", String(isAct));
    });

    const tabHost = document.getElementById("slide-tabs");
    tabHost.innerHTML = "";
    t.tabs.forEach((label, idx) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.id = `tab-${idx}`;
      btn.role = "tab";
      const isAct = idx === state.slideIdx;
      btn.className = "tab-btn" + (isAct ? " active" : "");
      btn.setAttribute("aria-selected", String(isAct));
      btn.setAttribute("aria-controls", "slide-content");
      const seal = document.createElement("span");
      seal.className = "tab-seal";
      seal.setAttribute("aria-hidden", "true");
      seal.textContent = DATA.seals[idx];
      const txt = document.createElement("span");
      txt.textContent = label;
      btn.appendChild(seal);
      btn.appendChild(txt);
      btn.onclick = () => goToSlide(idx);
      tabHost.appendChild(btn);
    });

    const slide = t.slides[state.slideIdx];
    document.getElementById("slide-seal").textContent = DATA.seals[state.slideIdx];
    document.getElementById("slide-title").textContent = slide.title;
    document.getElementById("slide-subtitle").textContent = slide.sub;

    const pillsHost = document.getElementById("step-pills");
    pillsHost.innerHTML = "";
    slide.steps.forEach((label, idx) => {
      const pill = document.createElement("button");
      pill.type = "button";
      const isAct = idx === state.stepIdx;
      pill.className = "step-pill" + (isAct ? " active" : "");
      pill.setAttribute("aria-pressed", String(isAct));
      pill.textContent = label;
      pill.onclick = () => setStep(idx, false);
      pillsHost.appendChild(pill);
    });

    document.getElementById("notes-text").textContent = slide.notes[state.stepIdx] || slide.notes[0];
    document.getElementById("notes-bar").classList.toggle("hidden", !state.notesOpen);

    syncTechDrawer();
    syncActiveStepCards();
  }

  function syncActiveStepCards() {
    document.querySelectorAll(".step-card").forEach((el, idx) => {
      const act = idx === state.stepIdx;
      el.classList.toggle("active", act);
      el.setAttribute("aria-pressed", String(act));
    });
  }

  function syncTechDrawer() {
    const drawer = document.getElementById("tech-drawer");
    if (!drawer) return;
    drawer.classList.toggle("hidden", !state.showTech);
  }

  function setLang(lang) {
    state.lang = lang;
    renderTopControls();
    mountSlideBody();
  }

  function toggleTheme() {
    state.theme = state.theme === "dark" ? "light" : "dark";
    renderTopControls();
  }

  function toggleDepth() {
    state.showTech = !state.showTech;
    renderTopControls();
  }

  function toggleNotes() {
    state.notesOpen = !state.notesOpen;
    renderTopControls();
  }

  function goToSlide(idx) {
    const totalSlides = DATA.ui[state.lang].tabs.length;
    state.slideIdx = (idx + totalSlides) % totalSlides;
    state.stepIdx = 0;
    state.lastStepSwitchMs = performance.now();
    if (state.slideIdx === 5) {
      state.whyDomain = "hanzi";
      state.whySelectedId = "ours_mnet";
    }
    renderTopControls();
    mountSlideBody();
  }

  function prevSlide() { goToSlide(state.slideIdx - 1); }
  function nextSlide() { goToSlide(state.slideIdx + 1); }

  function setStep(idx, keepPlay = true) {
    const maxSteps = DATA.ui[state.lang].slides[state.slideIdx].steps.length;
    state.stepIdx = ((idx % maxSteps) + maxSteps) % maxSteps;
    state.lastStepSwitchMs = performance.now();
    if (!keepPlay) state.playing = false;

    /* Sync Slide 6 alternative domain cleanly with steps 1-3 */
    if (state.slideIdx === 5) {
      const targetDomain = state.stepIdx === 1 ? "tone" : (state.stepIdx === 2 ? "cat" : "hanzi");
      if (state.whyDomain !== targetDomain && state.stepIdx < 3) {
        state.whyDomain = targetDomain;
        state.whySelectedId = targetDomain === "hanzi" ? "ours_mnet" : (targetDomain === "tone" ? "ours_tone" : "ours_cat");
        renderTopControls();
        mountSlideBody();
        return;
      }
    }

    renderTopControls();
  }

  function prevStep() { setStep(state.stepIdx - 1, false); }
  function nextStep() { setStep(state.stepIdx + 1, false); }

  function togglePlay() {
    state.playing = !state.playing;
    state.lastStepSwitchMs = performance.now();
    renderTopControls();
  }

  /* --------------------------------------------------------------------------
     3. DOM BUILDERS FOR ALL 6 VARIED SLIDE COMPOSITIONS
     -------------------------------------------------------------------------- */
  function buildStepCardsHtml(slideIdx) {
    const cards = DATA.ui[state.lang].slides[slideIdx].stepCards;
    if (!cards) return "";
    return `<div class="step-strip">${cards.map((c, idx) => `
      <button type="button" class="step-card ${idx === state.stepIdx ? "active" : ""}" data-step="${idx}" aria-pressed="${idx === state.stepIdx}">
        <span class="step-card-head">
          <span>${c.title}</span>
          <span class="step-badge">${c.badge}</span>
        </span>
        <span class="step-card-body">${c.body}</span>
      </button>
    `).join("")}</div>`;
  }

  function buildTechDrawerHtml(slideIdx) {
    const html = DATA.ui[state.lang].slides[slideIdx].techDrawer || "";
    return `<div id="tech-drawer" class="tech-drawer ${state.showTech ? "" : "hidden"}">${html}</div>`;
  }

  function wireStepCards() {
    document.querySelectorAll(".step-card").forEach(btn => {
      btn.onclick = () => {
        const idx = parseInt(btn.dataset.step, 10);
        if (!Number.isNaN(idx)) setStep(idx, false);
      };
    });
  }

  function updateStrokeStatusLabel() {
    const el = document.getElementById("stroke-status-box");
    if (!el) return;
    const strokes = state.userStrokes.length > 0 ? state.userStrokes : DATA.hanziPresets[state.drawPreset];
    const count = strokes.length;
    const isOk = count >= 2;
    el.className = "stroke-status " + (isOk ? "ok" : "warn");
    if (state.lang === "zh") {
      el.textContent = isOk
        ? `当前笔画: ${count} 笔 (通过防单点校验)`
        : `当前笔画: ${count} 笔 (请至少写满 2 笔以防作弊)`;
    } else if (state.lang === "en") {
      el.textContent = isOk
        ? `Strokes drawn: ${count} (Valid, anti-cheat passed)`
        : `Strokes drawn: ${count} (Add at least 1 more stroke)`;
    } else {
      el.textContent = isOk
        ? `Jumlah goresan: ${count} (Valid, lolos anti-curang)`
        : `Jumlah goresan: ${count} (Tambah min. 1 goresan lagi)`;
    }
  }

  function mountSlideBody() {
    const host = document.getElementById("slide-content");
    const lang = state.lang;
    host.setAttribute("aria-labelledby", `tab-${state.slideIdx}`);

    if (state.slideIdx === 0) {
      /* Slide 1: Ecosystem Overview + Dataset Scale Ribbon */
      host.className = "slide-body";
      host.innerHTML = `
        <div class="panel">
          <div class="panel-header-row">
            <h2 class="panel-title">${lang === "zh" ? "点击筛选单路 AI 模型演示" : lang === "en" ? "FOCUS INDIVIDUAL AI PIPELINES" : "SOROT ALUR MASING-MASING MODEL"}</h2>
            <div class="preset-row" role="group" aria-label="Filter jalur model">
              <button type="button" class="chip-btn ${state.overviewFocus === "all" ? "active" : ""}" data-focus="all">${lang === "zh" ? "全部 3 个模型" : lang === "en" ? "All 3 Models" : "Semua (3 Model)"}</button>
              <button type="button" class="chip-btn ${state.overviewFocus === "writing" ? "active" : ""}" data-focus="writing">${lang === "zh" ? "1. 手写识别" : lang === "en" ? "1. Writing AI" : "1. Model Tulisan"}</button>
              <button type="button" class="chip-btn ${state.overviewFocus === "tone" ? "active" : ""}" data-focus="tone">${lang === "zh" ? "2. 声调评判" : lang === "en" ? "2. Tone AI" : "2. Model Suara"}</button>
              <button type="button" class="chip-btn ${state.overviewFocus === "cat" ? "active" : ""}" data-focus="cat">${lang === "zh" ? "3. CAT 调度" : lang === "en" ? "3. CAT Scheduler" : "3. Otak CAT"}</button>
            </div>
          </div>
          <div class="canvas-wrap"><canvas id="main-canvas" class="stage-canvas" aria-label="Diagram alur kerja 3 model AI offline"></canvas></div>
        </div>
        <div class="stat-ribbon">
          <div class="stat-card">
            <span class="stat-kicker">${lang === "zh" ? "模型 1 · CASIA-HWDB 数据集" : lang === "en" ? "MODEL 1 · CASIA-HWDB DATASET" : "MODEL 1 · DATASET CASIA-HWDB"}</span>
            <span class="stat-value">896.020 ${lang === "zh" ? "张图片" : lang === "en" ? "images" : "gambar"}</span>
            <span class="stat-note">${lang === "zh" ? "416.745 训练 + 46.305 验证 + 432.970 独立测试 (3.087 类 · 98.53% Top-5)" : lang === "en" ? "416,745 train + 46,305 val + 432,970 unseen writer test (3,087 classes)" : "416.745 latih + 46.305 val + 432.970 uji penulis baru (3.087 huruf HSK 1-9)"}</span>
          </div>
          <div class="stat-card">
            <span class="stat-kicker">${lang === "zh" ? "模型 2 · AISHELL-3 + BZNSYP" : lang === "en" ? "MODEL 2 · AISHELL-3 + BZNSYP" : "MODEL 2 · DATASET AISHELL-3 + BZNSYP"}</span>
            <span class="stat-value">90.546 ${lang === "zh" ? "条语音" : lang === "en" ? "clips" : "klip suara"}</span>
            <span class="stat-note">${lang === "zh" ? "71.964 训练 + 8.990 验证 + 8.992 新说话人 + 600 跨库 (90.73% 准)" : lang === "en" ? "71,964 train + 8,990 val + 8,992 unseen speakers + 600 cross-corpus" : "71.964 latih + 8.990 val + 8.992 uji speaker baru + 600 BZNSYP (90,73%)"}</span>
          </div>
          <div class="stat-card">
            <span class="stat-kicker">${lang === "zh" ? "模型 3 · 词表与成对学生模拟" : lang === "en" ? "MODEL 3 · HSK LEXICON & TRACES" : "MODEL 3 · KOSAKATA & SIMULASI CAT"}</span>
            <span class="stat-value">11.073 ${lang === "zh" ? "词 / 1.000 人" : lang === "en" ? "words / 1,000 test" : "kata / 1.000 uji"}</span>
            <span class="stat-note">${lang === "zh" ? "179.807 训练交互 + 40.213 验证 + 1.000 成对独立学生对照" : lang === "en" ? "179,807 train interactions + 40,213 val + 1,000 paired clone test" : "179.807 interaksi latih + 40.213 val + 1.000 uji berpasangan identik"}</span>
          </div>
        </div>
        ${buildTechDrawerHtml(0)}
      `;
      host.querySelectorAll("[data-focus]").forEach(btn => {
        btn.onclick = () => {
          state.overviewFocus = btn.dataset.focus;
          if (state.overviewFocus === "writing") state.stepIdx = 1;
          else if (state.overviewFocus === "tone") state.stepIdx = 2;
          else if (state.overviewFocus === "cat") state.stepIdx = 3;
          else state.stepIdx = 0;
          state.playing = false;
          renderTopControls();
          mountSlideBody();
        };
      });
    } else if (state.slideIdx === 1) {
      /* Slide 2: Model 1 Hanzi Handwriting + Twin Errors + Quantization Speed */
      host.className = "slide-body";
      const presetBtns = Object.keys(DATA.hanziPresets).map(ch =>
        `<button type="button" class="chip-btn ${state.drawPreset === ch && state.userStrokes.length === 0 ? "active" : ""}" data-hanzi="${ch}">${ch}</button>`
      ).join("");
      const twinCountSuffix = lang === "zh" ? " 例" : lang === "en" ? " cases" : " kasus";
      const twinRows = DATA.facts.hanziTwinPairs.map(p => `
        <tr>
          <td><strong>${p.pair}</strong></td>
          <td>${p.count}${twinCountSuffix}</td>
          <td>${lang === "zh" ? p.whyZh : lang === "en" ? p.whyEn : p.whyId}</td>
        </tr>
      `).join("");
      const quantRows = DATA.facts.hanziQuant.map(q => `
        <tr class="${q.deployed ? "highlight-row" : ""}">
          <td>${lang === "zh" ? q.vZh : lang === "en" ? q.vEn : q.vId}</td>
          <td>${q.size}</td>
          <td>${q.top1} / ${q.top5}</td>
          <td>${q.meanMs}</td>
        </tr>
      `).join("");

      host.innerHTML = `
        <div class="layout-writing">
          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "手写测试区 (可鼠标书写)" : lang === "en" ? "INTERACTIVE HANZI PAD" : "KOTAK TULIS INTERAKTIF"}</h2>
            <div class="draw-box"><canvas id="pad-canvas" class="stage-canvas" aria-label="Kanvas latihan menulis huruf Hanzi"></canvas></div>
            <div id="stroke-status-box" class="stroke-status ok" role="status"></div>
            <div class="preset-row" role="group" aria-label="Contoh huruf Hanzi">
              ${presetBtns}
              <button type="button" class="chip-btn" id="btn-clear-pad">${lang === "zh" ? "清空重写" : lang === "en" ? "Clear" : "Hapus"}</button>
            </div>
            <label class="toggle-label" for="chk-corner">
              <span>${lang === "zh" ? "模拟写得偏小或偏在角落" : lang === "en" ? "Simulate Tiny / Corner Writing" : "Simulasi Tulisan Kecil di Pojok"}</span>
              <input type="checkbox" id="chk-corner" ${state.cornerSim ? "checked" : ""} />
            </label>
          </div>

          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "四步工作流程 (896.020 张数据 · 3.087 类)" : lang === "en" ? "4-STAGE RECOGNITION FLOW (896,020 IMAGES · 3,087 CLASSES)" : "4 TAHAP CARA KERJA (896.020 GAMBAR · 3.087 HURUF HSK)"}</h2>
            <div class="canvas-wrap" style="min-height:255px;"><canvas id="main-canvas" class="stage-canvas" aria-label="Animasi 4 tahap Model Tulisan Hanzi"></canvas></div>
            ${buildStepCardsHtml(1)}
          </div>
        </div>

        <div class="inline-grid-2">
          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "常见错例分析：几乎全错在“孪生汉字”(432.970 测试集)" : lang === "en" ? "REAL CONFUSION PAIRS: MOST ERRORS ARE VISUAL TWINS (432,970 TEST)" : "BUKTI ERROR NYATA: MAYORITAS HANYA TERTUKAR HURUF KEMBAR"}</h2>
            <table class="data-table">
              <thead><tr><th>${lang === "zh" ? "混淆字对" : lang === "en" ? "Pair" : "Huruf Kembar"}</th><th>${lang === "zh" ? "次数" : lang === "en" ? "Count" : "Kasus"}</th><th>${lang === "zh" ? "视觉差异" : lang === "en" ? "Why Confused" : "Kenapa Mirip?"}</th></tr></thead>
              <tbody>${twinRows}</tbody>
            </table>
          </div>
          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "手机端速度与体积对比：为何选 FP16 而非 INT8" : lang === "en" ? "ON-DEVICE BENCHMARK: WHY FP16 BEATS INT8 ON CPU" : "KECEPATAN DI HP: KENAPA FP16 DIPILIH DARI INT8"}</h2>
            <table class="data-table">
              <thead><tr><th>${lang === "zh" ? "版本" : lang === "en" ? "Variant" : "Varian"}</th><th>${lang === "zh" ? "体积" : lang === "en" ? "Size" : "Ukuran"}</th><th>Top-1 / Top-5</th><th>${lang === "zh" ? "耗时" : lang === "en" ? "Latency" : "Kecepatan"}</th></tr></thead>
              <tbody>${quantRows}</tbody>
            </table>
          </div>
        </div>
        ${buildTechDrawerHtml(1)}
      `;
      wireDrawingPad();
      wireStepCards();
      updateStrokeStatusLabel();
      host.querySelectorAll("[data-hanzi]").forEach(btn => {
        btn.onclick = () => { state.drawPreset = btn.dataset.hanzi; state.userStrokes = []; mountSlideBody(); };
      });
      document.getElementById("btn-clear-pad").onclick = () => { state.userStrokes = []; mountSlideBody(); };
      document.getElementById("chk-corner").onchange = e => { state.cornerSim = e.target.checked; };
    } else if (state.slideIdx === 2) {
      /* Slide 3: Model 2 Part A (Speech -> Features, matching Slide 2 newbie clarity) */
      host.className = "slide-body";
      const toneBtns = Object.entries(DATA.tonePresets).map(([k, v]) => {
        const lbl = lang === "zh" ? v.labelZh : lang === "en" ? v.labelEn : v.labelId;
        return `<button type="button" class="chip-btn ${state.tonePreset === k ? "active" : ""}" data-tone="${k}">${lbl}</button>`;
      }).join("");
      host.innerHTML = `
        <div class="panel">
          <div class="panel-header-row">
            <div class="preset-row" role="group" aria-label="Pilih contoh nada Mandarin">${toneBtns}</div>
            <div class="preset-row" role="group" aria-label="Simulasi suara pria dan wanita">
              <button type="button" class="chip-btn ${state.voiceMode === "compare" ? "active" : ""}" data-voice="compare">${lang === "zh" ? "对比男声与女声" : lang === "en" ? "Compare Male vs Female" : "Bandingkan Pria vs Wanita"}</button>
              <button type="button" class="chip-btn ${state.voiceMode === "male" ? "active" : ""}" data-voice="male">${lang === "zh" ? "低音男声 (~90Hz)" : lang === "en" ? "Male (~90 Hz)" : "Suara Pria (~90 Hz)"}</button>
              <button type="button" class="chip-btn ${state.voiceMode === "female" ? "active" : ""}" data-voice="female">${lang === "zh" ? "高音女声 (~280Hz)" : lang === "en" ? "Female (~280 Hz)" : "Suara Wanita (~280 Hz)"}</button>
            </div>
          </div>
          <div class="canvas-wrap"><canvas id="main-canvas" class="stage-canvas" aria-label="Animasi 4 tahap mengubah suara menjadi peta bunyi dan kurva nada"></canvas></div>
          ${buildStepCardsHtml(2)}
        </div>
        ${buildTechDrawerHtml(2)}
      `;
      wireStepCards();
      host.querySelectorAll("[data-tone]").forEach(btn => {
        btn.onclick = () => { state.tonePreset = btn.dataset.tone; mountSlideBody(); };
      });
      host.querySelectorAll("[data-voice]").forEach(btn => {
        btn.onclick = () => { state.voiceMode = btn.dataset.voice; mountSlideBody(); };
      });
    } else if (state.slideIdx === 3) {
      /* Slide 4: Model 2 Part B (Two-Branch Neural Network + 2D Score Map + Unseen Results) */
      host.className = "slide-body";
      const toneBtns = Object.entries(DATA.tonePresets).map(([k, v]) => {
        const lbl = lang === "zh" ? v.labelZh : lang === "en" ? v.labelEn : v.labelId;
        return `<button type="button" class="chip-btn ${state.tonePreset === k ? "active" : ""}" data-tone="${k}">${lbl}</button>`;
      }).join("");
      const toneQuantRows = DATA.facts.toneQuant.map(q => `
        <tr class="${q.tag === "apk" ? "highlight-row" : ""}">
          <td>${lang === "zh" ? q.vZh : lang === "en" ? q.vEn : q.vId}</td>
          <td>${q.size}</td>
          <td>${q.meanMs}</td>
          <td>${q.toneAcc}</td>
        </tr>
      `).join("");
      const s4BulletsHtml = lang === "zh"
        ? `• <strong>5 声调准确率 (端侧实测): 90.73%</strong> (Macro F1: 91.01% · 音素: 89.17%)<br />
           • <strong>无方言与音高偏见:</strong> 北方 90.89% vs 南方 90.74% (仅差 0.15%)<br />
           • <strong>跨语料零样本 (BZNSYP 600 条):</strong> 未微调直接达 89.01%<br />
           • <strong>战斗模拟 (N=2,400):</strong> 词对 88.7% 命中 (73.6% 暴击)；调错 85.3% 鼓励命中；<strong>错词 99.8% 拦截 (Miss)</strong>`
        : lang === "en"
        ? `• <strong>5-Tone Accuracy (On-Device): 90.73%</strong> (Macro F1: 91.01% · Phoneme: 89.17%)<br />
           • <strong>Zero Dialect Bias:</strong> North 90.89% vs South 90.74% (only 0.15% diff)<br />
           • <strong>Cross-Corpus Zero-Shot (BZNSYP 600 clips):</strong> 89.01% with no retraining<br />
           • <strong>Battle Sim (N=2,400):</strong> Correct word 88.7% hits (73.6% Crit); Wrong tone 85.3% Hit; <strong>Foil word 99.8% rejected (Miss)</strong>`
        : `• <strong>5-Tone Acc (Runtime HP): 90,73%</strong> (Macro F1: 91,01% · Fonem: 89,17%)<br />
           • <strong>Bebas Bias Wilayah &amp; Suara:</strong> Utara 90,89% vs Selatan 90,74% (selisih cuma 0,15%)<br />
           • <strong>Uji Dataset Luar (BZNSYP 600 klip):</strong> 89,01% akurat tanpa dilatih ulang<br />
           • <strong>Simulasi Battle (N=2.400):</strong> Kata benar 88,7% serang (73,6% Crit); Salah nada 85,3% Hit; <strong>Salah kata 99,8% ditolak (Miss)</strong>`;

      host.innerHTML = `
        <div class="panel">
          <div class="panel-header-row">
            <div class="preset-row" role="group" aria-label="Contoh kata untuk uji nada">${toneBtns}</div>
            <div class="preset-row" role="group" aria-label="Uji titik pada peta keputusan">
              <button type="button" class="chip-btn" id="btn-probe-miss">${lang === "zh" ? "试测：读错词" : lang === "en" ? "Test: Wrong Word" : "Uji: Salah Kata"}</button>
              <button type="button" class="chip-btn" id="btn-probe-hit">${lang === "zh" ? "试测：词对调错" : lang === "en" ? "Test: Tone Off" : "Uji: Nada Meleset"}</button>
              <button type="button" class="chip-btn" id="btn-probe-crit">${lang === "zh" ? "试测：词调全对" : lang === "en" ? "Test: Exact Crit" : "Uji: Sempurna"}</button>
            </div>
          </div>
          <div class="canvas-wrap"><canvas id="main-canvas" class="stage-canvas" aria-label="Diagram jaringan dua cabang dan peta skor 2 dimensi"></canvas></div>
          ${buildStepCardsHtml(3)}
        </div>

        <div class="inline-grid-2">
          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "17 位未见说话人实测 (8.992 条) + 战斗防作弊" : lang === "en" ? "17 UNSEEN SPEAKERS (8,992 CLIPS) & ANTI-CHEAT STATS" : "HASIL NYATA 17 SPEAKER BARU (8.992 KLIP) & ANTI-CURANG"}</h2>
            <div style="font-size:12.5px;line-height:1.55;color:var(--text);">
              ${s4BulletsHtml}
            </div>
          </div>
          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "端侧版本：为何 APK 装 FP16 (6.88 MB) 而非 INT8" : lang === "en" ? "ON-DEVICE VERSIONS: WHY APK USES FP16 FOR STABILITY" : "VERSI DI HP: KENAPA APK PASANG FP16 (6,88 MB)"}</h2>
            <table class="data-table">
              <thead><tr><th>${lang === "zh" ? "版本" : lang === "en" ? "Variant" : "Varian"}</th><th>${lang === "zh" ? "体积" : lang === "en" ? "Size" : "Ukuran"}</th><th>${lang === "zh" ? "耗时" : lang === "en" ? "Latency" : "Waktu"}</th><th>Tone Acc</th></tr></thead>
              <tbody>${toneQuantRows}</tbody>
            </table>
          </div>
        </div>
        ${buildTechDrawerHtml(3)}
      `;
      wireStepCards();
      wireDecisionMapCanvas();
      host.querySelectorAll("[data-tone]").forEach(btn => {
        btn.onclick = () => { state.tonePreset = btn.dataset.tone; mountSlideBody(); };
      });
      document.getElementById("btn-probe-miss").onclick = () => { state.probeX = 34; state.probeY = 62; setStep(3, false); };
      document.getElementById("btn-probe-hit").onclick = () => { state.probeX = 86; state.probeY = 44; setStep(3, false); };
      document.getElementById("btn-probe-crit").onclick = () => { state.probeX = 91; state.probeY = 89; setStep(3, false); };
    } else if (state.slideIdx === 4) {
      /* Slide 5: Model 3 CAT-QUEST Scheduler & 1,000-Learner Paired Results */
      host.className = "slide-body";
      const pairedRows = DATA.facts.catPairedResults.map(r => `
        <tr class="${r.id === "flow" || r.id === "frust" || r.id === "ret72" || r.id === "solid" ? "highlight-row" : ""}">
          <td>${lang === "zh" ? r.lblZh : lang === "en" ? r.lblEn : r.lblId}</td>
          <td>${r.a}</td>
          <td><strong>${r.b}</strong></td>
          <td><strong>${r.delta}</strong></td>
          <td>d = ${r.d}</td>
        </tr>
      `).join("");

      host.innerHTML = `
        <div class="layout-cat">
          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "模拟学生参数" : lang === "en" ? "LEARNER SIMULATOR" : "ATUR KONDISI SISWA"}</h2>
            <div class="slider-card">
              <div class="slider-top">
                <label for="theta-slider">${lang === "zh" ? "学生水平 (HSK 1 -> 6+)" : lang === "en" ? "Ability Level (HSK 1 -> 6+)" : "Kemampuan Siswa (HSK 1 -> 6+)"}</label>
                <span class="slider-val" id="theta-readout"></span>
              </div>
              <input id="theta-slider" type="range" min="-2.0" max="2.0" step="0.1" value="${state.theta}" />
            </div>

            <div class="slider-card">
              <div class="slider-top">
                <label for="hours-slider">${lang === "zh" ? "距离上次复习经过小时" : lang === "en" ? "Hours Since Last Seen" : "Waktu Sejak Terakhir Dilihat"}</label>
                <span class="slider-val" id="hours-readout"></span>
              </div>
              <input id="hours-slider" type="range" min="1" max="72" step="1" value="${state.elapsedHours}" />
            </div>

            <div class="stat-card">
              <span class="stat-kicker">${lang === "zh" ? "Engine B 核心规格" : lang === "en" ? "ENGINE B SPEC" : "UKURAN & KECEPATAN AI"}</span>
              <span class="stat-value">16,18 KB · 0,018 ms</span>
              <span class="stat-note">${lang === "zh" ? "读取 12 项课堂表现特征，每次批量评分 64 个候选词，瞄准 72.5% 心流区。" : lang === "en" ? "Reads 12 live app signals to score 64 words per turn targeting 72.5% recall." : "Membaca 12 catatan belajar nyata di HP untuk menilai 64 kandidat kata sekaligus."}</span>
            </div>

            <div class="stat-card">
              <span class="stat-kicker">${lang === "zh" ? "为何选 31.5 个词而不是 51.1 个词？" : lang === "en" ? "WHY 31.5 WORDS BEATS 51.1 WORDS" : "KENAPA FOKUS 31,5 KATA LEBIH KUAT?"}</span>
              <span class="stat-note">${lang === "zh" ? "72 回合内少贪多（每词间隔复习 2.3 次），才能让 72 小时牢固记住的词从 0 升到 1.29。" : lang === "en" ? "Engine A spreads 72 turns thinly across 51 words (0.00 survive 72h). Engine B focuses on ~31.5 words at ~2.3 timed reviews." : "Dalam 72 giliran, Engine A menyebar ke 51 kata (semua lupa dalam 72 jam = 0,00). Engine B fokus mengulang 31,5 kata inti tepat saat hampir lupa!"}</span>
            </div>
          </div>

          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "自适应调度与 72 小时遗忘可视化 (11.073 词库 · 1.000 人对比)" : lang === "en" ? "FLOW ZONE & FORGETTING VISUALIZER (11,073 VOCAB · 1,000 PAIRED TEST)" : "GRAFIK ZONA PAS, KURVA LUPA & HASIL UJI 1.000 MURID SAMA"}</h2>
            <div class="canvas-wrap" style="min-height:270px;"><canvas id="main-canvas" class="stage-canvas" aria-label="Grafik adaptif CAT-QUEST dan perbandingan 1.000 murid"></canvas></div>
            ${buildStepCardsHtml(4)}
          </div>
        </div>

        <div class="panel">
          <h2 class="panel-title">${lang === "zh" ? "1.000 名克隆学生 72 回合 + 72 小时后测对比表" : lang === "en" ? "PAIRED N=1,000 SIMULATION (72 TURNS + 72H DELAYED POST-TEST)" : "HASIL UJI BERPASANGAN N=1.000 MURID IDENTIK (72 GILIRAN + TES ULANG 72 JAM)"}</h2>
          <table class="data-table">
            <thead>
              <tr>
                <th>${lang === "zh" ? "评估指标" : lang === "en" ? "Metric" : "Metrik Evaluasi"}</th>
                <th>Engine A (Shuffle-Bag)</th>
                <th>Engine B (TFLite CAT)</th>
                <th>${lang === "zh" ? "变化" : lang === "en" ? "Change" : "Perubahan"}</th>
                <th>Effect Size</th>
              </tr>
            </thead>
            <tbody>${pairedRows}</tbody>
          </table>
        </div>
        ${buildTechDrawerHtml(4)}
      `;
      wireStepCards();
      const updateCatReadouts = () => {
        const thEl = document.getElementById("theta-readout");
        const hrEl = document.getElementById("hours-readout");
        if (thEl) thEl.textContent = (state.theta >= 0 ? "+" : "") + state.theta.toFixed(1);
        if (hrEl) hrEl.textContent = `${state.elapsedHours} ${lang === "zh" ? "小时" : lang === "en" ? "hrs" : "jam"}`;
      };
      updateCatReadouts();
      document.getElementById("theta-slider").oninput = e => {
        state.theta = parseFloat(e.target.value);
        if (state.stepIdx >= 2) setStep(1, false);
        updateCatReadouts();
      };
      document.getElementById("hours-slider").oninput = e => {
        state.elapsedHours = parseInt(e.target.value, 10);
        if (state.stepIdx >= 2) setStep(1, false);
        updateCatReadouts();
      };
    } else if (state.slideIdx === 5) {
      /* Slide 6: Why These Three Models Over Popular Alternatives */
      host.className = "slide-body";
      const items = DATA.comparisons[state.whyDomain][lang];
      const listHtml = items.map(item => {
        const isOurs = item.type === "ours";
        const isSel = item.id === state.whySelectedId;
        const tagCls = isOurs ? "tag-ours" : (item.type === "reject" ? "tag-reject" : "tag-warn");
        return `
          <button type="button" class="comp-card ${isOurs ? "ours" : ""} ${isSel ? "selected" : ""}" data-why-id="${item.id}" aria-pressed="${isSel}">
            <span class="comp-top">
              <span class="comp-name">${item.name}</span>
              <span class="comp-tag ${tagCls}">${item.tag}</span>
            </span>
            <span class="comp-reason">${item.reason}</span>
          </button>
        `;
      }).join("");

      host.innerHTML = `
        <div class="layout-defense">
          <div class="panel">
            <div class="panel-header-row">
              <h2 class="panel-title">${lang === "zh" ? "选择模型模块查看对比" : lang === "en" ? "PICK MODEL TO COMPARE" : "PILIH MODEL YANG DIBANDINGKAN"}</h2>
              <div class="preset-row" role="group" aria-label="Pilih domain model">
                <button type="button" class="chip-btn ${state.whyDomain === "hanzi" ? "active" : ""}" data-domain="hanzi">${lang === "zh" ? "1. 手写" : lang === "en" ? "1. Writing" : "1. Tulisan"}</button>
                <button type="button" class="chip-btn ${state.whyDomain === "tone" ? "active" : ""}" data-domain="tone">${lang === "zh" ? "2. 语音" : lang === "en" ? "2. Tone" : "2. Suara"}</button>
                <button type="button" class="chip-btn ${state.whyDomain === "cat" ? "active" : ""}" data-domain="cat">${lang === "zh" ? "3. CAT 调度" : lang === "en" ? "3. CAT" : "3. Jadwal CAT"}</button>
              </div>
            </div>
            <div class="comp-list">${listHtml}</div>
          </div>

          <div class="panel">
            <h2 class="panel-title">${lang === "zh" ? "直观可视化对比" : lang === "en" ? "VISUAL ENGINEERING COMPARISON" : "GAMBAR PERBANDINGAN KEPUTUSAN"}</h2>
            <div class="canvas-wrap"><canvas id="main-canvas" class="stage-canvas" aria-label="Visualisasi alasan pemilihan model dibandingkan alternatif populer"></canvas></div>
          </div>
        </div>
        ${buildTechDrawerHtml(5)}
      `;
      host.querySelectorAll("[data-domain]").forEach(btn => {
        btn.onclick = () => {
          state.whyDomain = btn.dataset.domain;
          state.whySelectedId = state.whyDomain === "hanzi" ? "ours_mnet" : (state.whyDomain === "tone" ? "ours_tone" : "ours_cat");
          const stepTarget = state.whyDomain === "hanzi" ? 0 : (state.whyDomain === "tone" ? 1 : 2);
          state.stepIdx = stepTarget;
          state.playing = false;
          renderTopControls();
          mountSlideBody();
        };
      });
      host.querySelectorAll("[data-why-id]").forEach(btn => {
        btn.onclick = () => {
          state.whySelectedId = btn.dataset.whyId;
          state.playing = false;
          host.querySelectorAll("[data-why-id]").forEach(c => {
            const act = c.dataset.whyId === state.whySelectedId;
            c.classList.toggle("selected", act);
            c.setAttribute("aria-pressed", String(act));
          });
          renderTopControls();
        };
      });
    }
  }

  /* --------------------------------------------------------------------------
     4. INTERACTIVE POINTER WIRING (WRITING PAD & 2D SCORE MAP)
     -------------------------------------------------------------------------- */
  function wireDrawingPad() {
    const pad = document.getElementById("pad-canvas");
    if (!pad) return;

    const getPos = e => {
      const r = pad.getBoundingClientRect();
      const cx = e.touches ? e.touches[0].clientX : e.clientX;
      const cy = e.touches ? e.touches[0].clientY : e.clientY;
      return {
        x: Math.max(0.02, Math.min(0.98, (cx - r.left) / r.width)),
        y: Math.max(0.02, Math.min(0.98, (cy - r.top) / r.height))
      };
    };

    pad.onpointerdown = e => {
      pad.setPointerCapture(e.pointerId);
      state.isDrawing = true;
      state.userStrokes.push([getPos(e)]);
      updateStrokeStatusLabel();
    };
    pad.onpointermove = e => {
      if (!state.isDrawing || state.userStrokes.length === 0) return;
      state.userStrokes[state.userStrokes.length - 1].push(getPos(e));
    };
    pad.onpointerup = () => { state.isDrawing = false; };
    pad.onpointercancel = () => { state.isDrawing = false; };
  }

  function wireDecisionMapCanvas() {
    const cv = document.getElementById("main-canvas");
    if (!cv) return;

    const handlePointer = e => {
      const r = cv.getBoundingClientRect();
      const px = e.clientX - r.left;
      const py = e.clientY - r.top;
      const x0 = r.width * 0.56, x1 = r.width * 0.95;
      const y0 = r.height * 0.14, y1 = r.height * 0.80;
      if (px >= x0 - 15 && px <= x1 + 15 && py >= y0 - 15 && py <= y1 + 15) {
        state.probeX = Math.round(Math.max(0, Math.min(100, ((px - x0) / (x1 - x0)) * 100)));
        state.probeY = Math.round(Math.max(0, Math.min(100, ((y1 - py) / (y1 - y0)) * 100)));
        state.stepIdx = 3;
        state.playing = false;
        renderTopControls();
      }
    };

    cv.onpointerdown = e => { state.isDraggingProbe = true; handlePointer(e); };
    cv.onpointermove = e => { if (state.isDraggingProbe) handlePointer(e); };
    cv.onpointerup = () => { state.isDraggingProbe = false; };
  }

  /* --------------------------------------------------------------------------
     5. CANVAS GEOMETRY HELPERS & PER-SLIDE RENDERERS
     -------------------------------------------------------------------------- */
  function fitCanvas(canvas) {
    if (!canvas) return null;
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    const rect = canvas.getBoundingClientRect();
    const w = Math.max(10, Math.round(rect.width * dpr));
    const h = Math.max(10, Math.round(rect.height * dpr));
    if (canvas.width !== w || canvas.height !== h) {
      canvas.width = w;
      canvas.height = h;
    }
    const ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    return { ctx, w: rect.width, h: rect.height };
  }

  function roundBox(ctx, x, y, w, h, r, fill, stroke, lw = 1.5) {
    ctx.beginPath();
    ctx.roundRect(x, y, w, h, r);
    if (fill) { ctx.fillStyle = fill; ctx.fill(); }
    if (stroke) { ctx.strokeStyle = stroke; ctx.lineWidth = lw; ctx.stroke(); }
  }

  function drawArrow(ctx, x1, y1, x2, y2, color, pulse, active, pal) {
    ctx.save();
    ctx.strokeStyle = active ? color : pal.border;
    ctx.lineWidth = active ? 2.4 : 1.3;
    ctx.beginPath();
    ctx.moveTo(x1, y1);
    ctx.lineTo(x2, y2);
    ctx.stroke();

    const ang = Math.atan2(y2 - y1, x2 - x1);
    ctx.fillStyle = active ? color : pal.border;
    ctx.beginPath();
    ctx.moveTo(x2, y2);
    ctx.lineTo(x2 - 8 * Math.cos(ang - 0.42), y2 - 8 * Math.sin(ang - 0.42));
    ctx.lineTo(x2 - 8 * Math.cos(ang + 0.42), y2 - 8 * Math.sin(ang + 0.42));
    ctx.closePath();
    ctx.fill();

    if (active && !reducedMotion) {
      const p = ((pulse % 1) + 1) % 1;
      const px = x1 + (x2 - x1) * p;
      const py = y1 + (y2 - y1) * p;
      ctx.fillStyle = color;
      ctx.beginPath();
      ctx.arc(px, py, 4, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.restore();
  }

  function getActiveStrokes() {
    const raw = state.userStrokes.length > 0 ? state.userStrokes : DATA.hanziPresets[state.drawPreset];
    if (!state.cornerSim) return raw;
    return raw.map(st => st.map(pt => ({ x: 0.56 + pt.x * 0.36, y: 0.56 + pt.y * 0.36 })));
  }

  function getStrokeBounds(strokes) {
    let minX = 1, maxX = 0, minY = 1, maxY = 0;
    strokes.forEach(s => s.forEach(p => {
      if (p.x < minX) minX = p.x;
      if (p.x > maxX) maxX = p.x;
      if (p.y < minY) minY = p.y;
      if (p.y > maxY) maxY = p.y;
    }));
    if (maxX <= minX) { minX = 0.2; maxX = 0.8; minY = 0.2; maxY = 0.8; }
    return { minX, maxX, minY, maxY };
  }

  function renderSlide0(ctx, w, h, now, pal, L) {
    const pulse = now * 0.00068;
    const f = state.overviewFocus;
    const st = state.stepIdx;
    const onW = (f === "all" || f === "writing") && (st === 0 || st === 1);
    const onT = (f === "all" || f === "tone") && (st === 0 || st === 2);
    const onC = (f === "all" || f === "cat") && (st === 0 || st === 3);

    const c1 = w * 0.03, w1 = w * 0.25;
    const c2 = w * 0.35, w2 = w * 0.31;
    const c3 = w * 0.73, w3 = w * 0.24;
    const rowH = h * 0.24;
    const ys = [h * 0.09, h * 0.38, h * 0.67];
    const activeFlags = [onW, onT, onC];

    /* Column headers */
    ctx.font = "800 11.5px system-ui";
    ctx.fillStyle = pal.gold;
    ctx.fillText(L.s1_inputTitle, c1, h * 0.055);
    ctx.fillText(L.s1_modelsTitle, c2, h * 0.055);
    ctx.fillText(L.s1_outTitle, c3, h * 0.055);

    const inputs = [L.s1_in1, L.s1_in2, L.s1_in3];
    const mTitles = [L.s1_m1, L.s1_m2, L.s1_m3];
    const mSubs = [L.s1_m1d, L.s1_m2d, L.s1_m3d];
    const outs = [L.s1_o1, L.s1_o2, L.s1_o3];

    for (let i = 0; i < 3; i++) {
      const active = activeFlags[i];
      const accent = i === 2 ? pal.jade : pal.gold;
      const tint = i === 2 ? pal.tintJade : pal.tintGold;

      roundBox(ctx, c1, ys[i], w1, rowH, 8, active ? pal.surfaceElev : pal.surface, active ? accent : pal.borderSoft, active ? 2 : 1.2);
      roundBox(ctx, c2, ys[i], w2, rowH, 8, active ? tint : pal.surface, active ? accent : pal.borderSoft, active ? 2.2 : 1.2);

      ctx.font = "700 12px system-ui"; ctx.fillStyle = active ? pal.text : pal.muted;
      ctx.fillText(inputs[i], c1 + 12, ys[i] + rowH * 0.56);

      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = active ? accent : pal.muted;
      ctx.fillText(mTitles[i], c2 + 12, ys[i] + 28);
      ctx.font = "11.5px system-ui"; ctx.fillStyle = active ? pal.text : pal.muted;
      ctx.fillText(mSubs[i], c2 + 12, ys[i] + 50);

      drawArrow(ctx, c1 + w1, ys[i] + rowH * 0.5, c2, ys[i] + rowH * 0.5, accent, pulse + i * 0.25, active, pal);
      drawArrow(ctx, c2 + w2, ys[i] + rowH * 0.5, c3, h * (0.28 + i * 0.22), accent, pulse + 0.5 + i * 0.2, active, pal);
    }

    roundBox(ctx, c3, h * 0.16, w3, h * 0.68, 10, pal.surfaceElev, pal.jade, 2);
    ctx.font = "800 13px system-ui"; ctx.fillStyle = pal.jade;
    ctx.fillText("MaoCAT + CAT-QUEST", c3 + 14, h * 0.24);
    ctx.font = "12px system-ui"; ctx.fillStyle = pal.text;
    outs.forEach((line, idx) => {
      const bx = c3 + 12, by = h * (0.31 + idx * 0.17);
      roundBox(ctx, bx, by, w3 - 24, 42, 6, pal.surface, pal.borderSoft);
      ctx.fillStyle = pal.text;
      ctx.fillText(line, bx + 10, by + 25);
    });
  }

  function renderWritingPad(pal) {
    const pad = document.getElementById("pad-canvas");
    const info = fitCanvas(pad);
    if (!info) return;
    const { ctx, w, h } = info;
    ctx.clearRect(0, 0, w, h);

    /* Traditional tianzige brush practice guide grid */
    ctx.strokeStyle = pal.grid;
    ctx.lineWidth = 1;
    ctx.setLineDash([4, 4]);
    ctx.beginPath();
    ctx.moveTo(w / 2, 0); ctx.lineTo(w / 2, h);
    ctx.moveTo(0, h / 2); ctx.lineTo(w, h / 2);
    ctx.moveTo(0, 0); ctx.lineTo(w, h);
    ctx.moveTo(w, 0); ctx.lineTo(0, h);
    ctx.stroke();
    ctx.setLineDash([]);

    const strokes = getActiveStrokes();
    ctx.strokeStyle = pal.ink;
    ctx.lineWidth = 6;
    ctx.lineCap = "round";
    ctx.lineJoin = "round";
    strokes.forEach(s => {
      if (s.length === 0) return;
      ctx.beginPath();
      ctx.moveTo(s[0].x * w, s[0].y * h);
      for (let i = 1; i < s.length; i++) ctx.lineTo(s[i].x * w, s[i].y * h);
      ctx.stroke();
    });
  }

  function renderSlide1(ctx, w, h, now, pal, L) {
    renderWritingPad(pal);
    const step = state.stepIdx;
    const strokes = getActiveStrokes();
    const b = getStrokeBounds(strokes);
    const tAnim = reducedMotion ? 1 : Math.min(1, (now - state.lastStepSwitchMs) / 1300);

    const boxW = w * 0.22, boxH = h * 0.86;
    const gap = (w - 4 * boxW) / 5;
    const topY = h * 0.07;
    const titles = [L.s2_st1, L.s2_st2, L.s2_st3, L.s2_st4];

    for (let i = 0; i < 4; i++) {
      const bx = gap + i * (boxW + gap);
      const isCur = step === i;
      const isDone = i < step;
      const borderCol = isCur ? pal.gold : (isDone ? pal.jade : pal.borderSoft);
      roundBox(ctx, bx, topY, boxW, boxH, 10, isCur ? pal.surfaceElev : pal.surface, borderCol, isCur ? 2.2 : 1.2);

      ctx.font = "800 12px system-ui";
      ctx.fillStyle = isCur ? pal.gold : pal.text;
      ctx.fillText(titles[i], bx + 10, topY + 22);

      const cx = bx + 10, cy = topY + 34, cw = boxW - 20, ch = Math.min(cw, boxH * 0.56);
      if (i === 0) {
        roundBox(ctx, cx, cy, cw, ch, 6, pal.bg, pal.borderSoft);
        const totalPts = strokes.reduce((a, s) => a + s.length, 0);
        let drawn = 0;
        const maxShow = (!reducedMotion && step === 0) ? Math.max(2, Math.floor(((now * 0.0012) % 1.25) * totalPts)) : totalPts;
        ctx.strokeStyle = pal.ink; ctx.lineWidth = 3.2; ctx.lineCap = "round";
        strokes.forEach(s => {
          ctx.beginPath();
          s.forEach((pt, pi) => {
            if (drawn <= maxShow) {
              if (pi === 0) ctx.moveTo(cx + pt.x * cw, cy + pt.y * ch);
              else ctx.lineTo(cx + pt.x * cw, cy + pt.y * ch);
            }
            drawn++;
          });
          ctx.stroke();
        });
        ctx.setLineDash([4, 3]);
        ctx.strokeStyle = pal.crimson; ctx.lineWidth = 1.6;
        ctx.strokeRect(cx + b.minX * cw - 2, cy + b.minY * ch - 2, (b.maxX - b.minX) * cw + 4, (b.maxY - b.minY) * ch + 4);
        ctx.setLineDash([]);
        ctx.font = "700 11px system-ui";
        ctx.fillStyle = strokes.length >= 2 ? pal.jade : pal.crimson;
        const strokeTag = strokes.length >= 2 ? "(>= 2 OK)" : "(< 2 !)";
        ctx.fillText(`${L.s2_strokes}: ${strokes.length} ${strokeTag}`, cx, cy + ch + 20);
      } else if (i === 1) {
        const lerp = step >= 1 ? (step === 1 ? tAnim : 1) : 0;
        roundBox(ctx, cx, cy, cw, ch, 6, step >= 1 ? "#ffffff" : pal.bg, pal.borderSoft);
        const span = Math.max(0.08, Math.max(b.maxX - b.minX, b.maxY - b.minY));
        const targetScale = 0.80 / span;
        const cxMid = (b.minX + b.maxX) / 2, cyMid = (b.minY + b.maxY) / 2;

        ctx.strokeStyle = step >= 1 ? "#101116" : pal.muted;
        ctx.lineWidth = 3.8; ctx.lineCap = "round";
        strokes.forEach(s => {
          ctx.beginPath();
          s.forEach((pt, pi) => {
            const nx = 0.5 + (pt.x - cxMid) * targetScale;
            const ny = 0.5 + (pt.y - cyMid) * targetScale;
            const ix = pt.x + (nx - pt.x) * lerp;
            const iy = pt.y + (ny - pt.y) * lerp;
            if (pi === 0) ctx.moveTo(cx + ix * cw, cy + iy * ch);
            else ctx.lineTo(cx + ix * cw, cy + iy * ch);
          });
          ctx.stroke();
        });
        ctx.font = "11px system-ui"; ctx.fillStyle = pal.muted;
        ctx.fillText(L.s2_margin, cx, cy + ch + 20);
      } else if (i === 2) {
        roundBox(ctx, cx, cy, cw, ch * 0.66, 6, "#ffffff", pal.borderSoft);
        const span = Math.max(0.08, Math.max(b.maxX - b.minX, b.maxY - b.minY));
        const ts = 0.78 / span, mx = (b.minX + b.maxX) / 2, my = (b.minY + b.maxY) / 2;
        ctx.strokeStyle = "#101116"; ctx.lineWidth = 2.6;
        strokes.forEach(s => {
          ctx.beginPath();
          s.forEach((pt, pi) => {
            const x = cx + cw * 0.16 + (0.5 + (pt.x - mx) * ts) * cw * 0.68;
            const y = cy + (0.5 + (pt.y - my) * ts) * ch * 0.64;
            if (pi === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
          });
          ctx.stroke();
        });
        if (!reducedMotion && step >= 2) {
          const scanY = cy + ((now * 0.06) % (ch * 0.64));
          ctx.strokeStyle = pal.crimsonFill; ctx.lineWidth = 2;
          ctx.beginPath(); ctx.moveTo(cx, scanY); ctx.lineTo(cx + cw, scanY); ctx.stroke();
        }
        L.s2_feats.forEach((fl, fi) => {
          const fy = cy + ch * 0.74 + fi * 18;
          const bw = step >= 2 ? (0.42 + (reducedMotion ? 0.3 : 0.4 * Math.abs(Math.sin(now * 0.002 + fi)))) * (cw - 86) : 8;
          ctx.font = "11px system-ui"; ctx.fillStyle = pal.text;
          ctx.fillText(fl, cx, fy + 9);
          roundBox(ctx, cx + 82, fy + 1, Math.max(6, bw), 9, 4, pal.gold);
        });
      } else {
        const ranks = state.userStrokes.length > 0
          ? [{ ch: "?", score: 0.89 }, { ch: state.drawPreset, score: 0.07 }, { ch: "睛", score: 0.02 }]
          : (DATA.hanziRankPresets[state.drawPreset] || DATA.hanziRankPresets["好"]);
        ranks.forEach((r, ri) => {
          const ry = cy + ri * 40;
          const pct = step >= 3 ? r.score * tAnim : 0;
          roundBox(ctx, cx, ry, cw, 33, 6, ri === 0 && step >= 3 ? pal.tintJade : pal.bg, ri === 0 && step >= 3 ? pal.jade : pal.borderSoft);
          ctx.font = "800 17px system-ui"; ctx.fillStyle = pal.text;
          ctx.fillText(r.ch, cx + 10, ry + 22);
          ctx.font = "700 11.5px system-ui"; ctx.fillStyle = ri === 0 ? pal.jade : pal.muted;
          ctx.fillText(`#${ri + 1} (${(pct * 100).toFixed(1)}%)`, cx + 38, ry + 21);
        });
        ctx.font = "700 11px system-ui"; ctx.fillStyle = step >= 3 ? pal.jade : pal.muted;
        ctx.fillText(L.s2_win, cx, cy + 138);
        ctx.fillStyle = pal.muted;
        ctx.fillText(L.s2_multi, cx, cy + 156);
      }

      if (i < 3) {
        drawArrow(ctx, bx + boxW + 2, topY + boxH * 0.5, bx + boxW + gap - 2, topY + boxH * 0.5, i === 2 ? pal.jade : pal.gold, now * 0.001, step >= i, pal);
      }
    }
  }

  function renderSlide2(ctx, w, h, now, pal, L) {
    const preset = DATA.tonePresets[state.tonePreset];
    const step = state.stepIdx;
    const padL = 20, padR = 20, plotW = w - padL - padR;

    /* Band 1: Mic waveform + trimmed silence spans */
    const wy = 14, wh = h * 0.25;
    roundBox(ctx, padL, wy, plotW, wh, 8, pal.surface, step === 0 ? pal.gold : pal.borderSoft, step === 0 ? 2 : 1.2);
    ctx.font = "700 12px system-ui"; ctx.fillStyle = pal.gold;
    ctx.fillText(L.s3_waveTitle, padL + 12, wy + 20);

    const trimPct = 0.16;
    const trimL = padL + plotW * trimPct, trimR = padL + plotW * (1 - trimPct);
    ctx.fillStyle = pal.tintCrimson;
    ctx.fillRect(padL, wy + 28, trimL - padL, wh - 34);
    ctx.fillRect(trimR, wy + 28, padL + plotW - trimR, wh - 34);
    ctx.font = "700 10.5px system-ui"; ctx.fillStyle = pal.crimson;
    ctx.fillText(L.s3_trim, padL + 8, wy + wh - 10);
    ctx.fillText(L.s3_trim, trimR + 8, wy + wh - 10);

    ctx.strokeStyle = pal.jade; ctx.lineWidth = 1.8;
    ctx.beginPath();
    const midY = wy + wh * 0.62;
    const wavePhase = reducedMotion ? 0 : now * 0.01;
    for (let i = 0; i <= 180; i++) {
      const u = i / 180;
      const x = padL + u * plotW;
      const inVoice = u > trimPct && u < (1 - trimPct);
      const env = inVoice ? Math.sin(((u - trimPct) / (1 - 2 * trimPct)) * Math.PI) : 0.06;
      const amp = (wh * 0.28) * env * Math.sin(u * 90 + wavePhase);
      if (i === 0) ctx.moveTo(x, midY + amp); else ctx.lineTo(x, midY + amp);
    }
    ctx.stroke();

    /* Bottom-Left: 80-bin Sound Heatmap + Normalized Tone Curve */
    const my = wy + wh + 14, mh = h - my - 12;
    const leftW = plotW * 0.63, rightX = padL + leftW + 12, rightW = plotW - leftW - 12;
    roundBox(ctx, padL, my, leftW, mh, 8, pal.surface, step >= 1 ? pal.gold : pal.borderSoft, step >= 1 ? 2 : 1.2);

    const gx = padL + 12, gy = my + 32, gw = leftW - 24, gh = mh - 46;
    const cols = 60, rows = 18, cw = gw / cols, rh = gh / rows;
    const scanPos = reducedMotion ? 1 : ((now * 0.00032) % 1);
    const revealCols = step === 1 ? Math.max(6, Math.floor(scanPos * cols)) : (step >= 2 ? cols : 10);

    for (let c = 0; c < revealCols; c++) {
      const u = c / cols;
      const speechEnv = (u > 0.08 && u < 0.92) ? Math.sin(((u - 0.08) / 0.84) * Math.PI) : 0.1;
      for (let r = 0; r < rows; r++) {
        const rf = 1 - r / rows;
        const formant = Math.exp(-Math.pow((rf - (0.28 + 0.12 * Math.sin(u * 12))) * 4.5, 2)) +
                        0.60 * Math.exp(-Math.pow((rf - (0.62 - 0.15 * u)) * 5.2, 2));
        const val = Math.min(1, speechEnv * formant);
        ctx.fillStyle = state.theme === "light"
          ? `rgba(122, 89, 24, ${(0.08 + val * 0.68).toFixed(2)})`
          : `rgba(212, 175, 106, ${(0.10 + val * 0.72).toFixed(2)})`;
        ctx.fillRect(gx + c * cw, gy + r * rh, cw + 0.6, rh + 0.6);
      }
    }

    ctx.font = "700 11.5px system-ui"; ctx.fillStyle = pal.gold;
    ctx.fillText(L.s3_melTitle, gx, my + 20);

    if (step >= 2) {
      ctx.strokeStyle = pal.jade; ctx.lineWidth = 3.8;
      ctx.beginPath();
      for (let i = 0; i <= 80; i++) {
        const u = i / 80;
        const x = gx + 12 + u * (gw - 24);
        const y = gy + gh - preset.curve(u) * (gh * 0.78) - 8;
        if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
      }
      ctx.stroke();
      ctx.font = "700 11px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s3_pitchTitle, gx, gy + gh + 10);
    }

    /* Bottom-Right: Interactive Male (~90 Hz) vs Female (~280 Hz) Pitch Normalization Proof */
    roundBox(ctx, rightX, my, rightW, mh, 8, pal.surface, step >= 2 ? pal.jade : pal.borderSoft, step >= 2 ? 2 : 1.2);
    if (step === 3) {
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s3_tensorTitle, rightX + 12, my + 22);
      ctx.font = "800 17px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText("[1, 240, 88]", rightX + 12, my + 50);
      ctx.font = "11.5px system-ui"; ctx.fillStyle = pal.muted;
      ctx.fillText(L.s3_tensorSub, rightX + 12, my + 74);
      roundBox(ctx, rightX + 12, my + 90, rightW - 24, 28, 6, pal.tintJade, pal.jade);
      ctx.font = "700 11px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText("80 Mel + 8 YIN F0 / Energy / Tilt", rightX + 20, my + 108);
    } else {
      ctx.font = "800 12px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s3_compareTitle, rightX + 12, my + 22);
      const px0 = rightX + 14, py0 = my + 34, pw0 = rightW - 28, ph0 = mh - 66;
      roundBox(ctx, px0, py0, pw0, ph0, 6, pal.bg, pal.borderSoft);

      const showM = state.voiceMode === "compare" || state.voiceMode === "male";
      const showF = state.voiceMode === "compare" || state.voiceMode === "female";

      /* Raw pitch traces: high female (~280 Hz) at top, deep male (~90 Hz) at bottom */
      if (showF) {
        ctx.strokeStyle = pal.crimson; ctx.lineWidth = 2; ctx.setLineDash([4, 3]);
        ctx.beginPath();
        for (let i = 0; i <= 50; i++) {
          const u = i / 50;
          const x = px0 + 10 + u * (pw0 - 20);
          const y = py0 + ph0 * 0.30 - (preset.curve(u) - 0.5) * ph0 * 0.24;
          if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
        }
        ctx.stroke(); ctx.setLineDash([]);
        ctx.font = "10.5px system-ui"; ctx.fillStyle = pal.crimson;
        ctx.fillText(L.s3_femRaw, px0 + 8, py0 + 14);
      }

      if (showM) {
        ctx.strokeStyle = pal.gold; ctx.lineWidth = 2; ctx.setLineDash([4, 3]);
        ctx.beginPath();
        for (let i = 0; i <= 50; i++) {
          const u = i / 50;
          const x = px0 + 10 + u * (pw0 - 20);
          const y = py0 + ph0 * 0.80 - (preset.curve(u) - 0.5) * ph0 * 0.24;
          if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
        }
        ctx.stroke(); ctx.setLineDash([]);
        ctx.font = "10.5px system-ui"; ctx.fillStyle = pal.gold;
        ctx.fillText(L.s3_maleRaw, px0 + 8, py0 + ph0 - 8);
      }

      /* Shared normalized curve in the middle */
      ctx.strokeStyle = pal.jade; ctx.lineWidth = 3.2;
      ctx.beginPath();
      for (let i = 0; i <= 50; i++) {
        const u = i / 50;
        const x = px0 + 10 + u * (pw0 - 20);
        const y = py0 + ph0 * 0.55 - (preset.curve(u) - 0.5) * ph0 * 0.30;
        if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
      }
      ctx.stroke();
      ctx.font = "700 11px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s3_sameNorm, rightX + 12, my + mh - 10);
    }
  }

  function renderSlide3(ctx, w, h, now, pal, L) {
    const preset = DATA.tonePresets[state.tonePreset];
    const step = state.stepIdx;
    const pulse = now * 0.00075;

    const leftW = w * 0.52;
    const inX = 14, inW = 86;
    const bkX = 118, bkW = 128;
    const hX = 266, hW = Math.max(120, leftW - hX - 10);

    roundBox(ctx, inX, h * 0.32, inW, h * 0.30, 8, pal.surfaceElev, pal.gold);
    ctx.font = "700 11.5px system-ui"; ctx.fillStyle = pal.text;
    const inLines = L.s4_inBox.split("\n");
    inLines.forEach((ln, li) => ctx.fillText(ln, inX + 10, h * 0.43 + li * 16));

    roundBox(ctx, bkX, h * 0.28, bkW, h * 0.38, 10, step === 0 ? pal.tintGold : pal.surface, step === 0 ? pal.gold : pal.borderSoft, step === 0 ? 2.2 : 1.3);
    ctx.font = "700 11.5px system-ui"; ctx.fillStyle = step === 0 ? pal.gold : pal.text;
    L.s4_trunk.split("\n").forEach((ln, li) => ctx.fillText(ln, bkX + 10, h * 0.38 + li * 16));

    /* Direct Pitch Highway */
    ctx.save();
    ctx.strokeStyle = step === 2 ? pal.jade : pal.border;
    ctx.lineWidth = step === 2 ? 2.2 : 1.3;
    ctx.setLineDash([5, 3]);
    ctx.beginPath();
    ctx.moveTo(inX + inW * 0.5, h * 0.62);
    ctx.lineTo(inX + inW * 0.5, h * 0.87);
    ctx.lineTo(hX, h * 0.87);
    ctx.stroke();
    ctx.setLineDash([]);
    ctx.font = "700 10.5px system-ui"; ctx.fillStyle = pal.jade;
    ctx.fillText(L.s4_highway, inX + 14, h * 0.94);
    ctx.restore();

    /* Branch A & Branch B */
    roundBox(ctx, hX, h * 0.06, hW, h * 0.35, 10, step === 1 ? pal.tintGold : pal.surface, step === 1 ? pal.gold : pal.borderSoft, step === 1 ? 2.2 : 1.3);
    ctx.font = "800 11px system-ui"; ctx.fillStyle = pal.gold;
    ctx.fillText(L.s4_head1, hX + 10, h * 0.13);
    preset.syllables.forEach((sy, si) => {
      const sw = (hW - 24 - (preset.syllables.length - 1) * 6) / preset.syllables.length;
      const sx = hX + 10 + si * (sw + 6);
      roundBox(ctx, sx, h * 0.18, sw, h * 0.17, 6, step >= 1 ? pal.tintGold : pal.bg, step >= 1 ? pal.gold : pal.borderSoft);
      ctx.font = "700 11.5px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(sy, sx + 8, h * 0.285);
    });

    /* Gradient gate */
    roundBox(ctx, hX + 14, h * 0.435, hW - 28, 22, 6, pal.surfaceElev, pal.border);
    ctx.font = "700 10px system-ui"; ctx.fillStyle = pal.text;
    ctx.fillText(L.s4_gate, hX + 20, h * 0.435 + 14.5);

    roundBox(ctx, hX, h * 0.53, hW, h * 0.37, 10, step === 2 ? pal.tintJade : pal.surface, step === 2 ? pal.jade : pal.borderSoft, step === 2 ? 2.2 : 1.3);
    ctx.font = "800 11px system-ui"; ctx.fillStyle = pal.jade;
    ctx.fillText(L.s4_head2, hX + 10, h * 0.60);
    ["N1", "N2", "N3", "N4", "N5"].forEach((lb, li) => {
      const bw = (hW - 36) / 5;
      const bx = hX + 10 + li * (bw + 4);
      const prob = preset.toneProbs[li + 1];
      const barH = (step >= 2 ? prob : 0.16) * (h * 0.17);
      roundBox(ctx, bx, h * 0.83 - barH, bw - 2, Math.max(4, barH), 4, prob > 0.5 ? pal.jade : pal.border);
      ctx.font = "700 10px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(lb, bx + 4, h * 0.875);
    });

    drawArrow(ctx, inX + inW, h * 0.47, bkX, h * 0.47, pal.gold, pulse, true, pal);
    drawArrow(ctx, bkX + bkW, h * 0.39, hX, h * 0.24, pal.gold, pulse + 0.2, step >= 1, pal);
    drawArrow(ctx, bkX + bkW, h * 0.55, hX, h * 0.72, pal.jade, pulse + 0.4, step >= 2, pal);

    /* Right Side: Draggable 2D Decision Space */
    const x0 = w * 0.56, x1 = w * 0.95, pw = x1 - x0;
    const y0 = h * 0.14, y1 = h * 0.80, ph = y1 - y0;
    const xCut = x0 + 0.65 * pw;
    const yCut = y1 - 0.75 * ph;

    ctx.fillStyle = pal.tintCrimson; ctx.fillRect(x0, y0, xCut - x0, ph);
    ctx.fillStyle = pal.tintGold; ctx.fillRect(xCut, yCut, x1 - xCut, y1 - yCut);
    ctx.fillStyle = pal.tintJade; ctx.fillRect(xCut, y0, x1 - xCut, yCut - y0);

    ctx.strokeStyle = pal.border; ctx.lineWidth = 1.4;
    ctx.strokeRect(x0, y0, pw, ph);

    ctx.setLineDash([5, 4]);
    ctx.strokeStyle = pal.crimson; ctx.lineWidth = 2;
    ctx.beginPath(); ctx.moveTo(xCut, y0); ctx.lineTo(xCut, y1); ctx.stroke();
    ctx.strokeStyle = pal.jade;
    ctx.beginPath(); ctx.moveTo(xCut, yCut); ctx.lineTo(x1, yCut); ctx.stroke();
    ctx.setLineDash([]);

    ctx.font = "800 11px system-ui";
    ctx.fillStyle = pal.crimson;
    L.s4_miss.split("\n").forEach((ln, idx) => ctx.fillText(ln, x0 + 8, y0 + 20 + idx * 14));
    ctx.fillStyle = pal.jade;
    L.s4_crit.split("\n").forEach((ln, idx) => ctx.fillText(ln, xCut + 8, y0 + 20 + idx * 14));
    ctx.fillStyle = pal.gold;
    L.s4_hit.split("\n").forEach((ln, idx) => ctx.fillText(ln, xCut + 8, yCut + 20 + idx * 14));

    ctx.font = "700 11px system-ui"; ctx.fillStyle = pal.text;
    ctx.fillText(L.s4_mapTitle, x0, y0 - 10);
    ctx.fillText(L.s4_xAxis, x0 + 16, y1 + 19);
    ctx.save();
    ctx.translate(x0 - 11, y0 + ph * 0.76);
    ctx.rotate(-Math.PI / 2);
    ctx.fillText(L.s4_yAxis, 0, 0);
    ctx.restore();

    const activeX = step === 3 ? state.probeX : preset.sim;
    const activeY = step === 3 ? state.probeY : preset.score;
    const px = x0 + (activeX / 100) * pw;
    const py = y1 - (activeY / 100) * ph;
    const verdict = activeX < 65 ? "NO_MATCH (0% Miss)" : activeY >= 75 ? "EXACT_MATCH (120% Crit)" : "LENIENT (50% Hit)";
    const vCol = activeX < 65 ? pal.crimson : activeY >= 75 ? pal.jade : pal.gold;

    ctx.fillStyle = vCol;
    ctx.strokeStyle = pal.surface;
    ctx.lineWidth = 2.5;
    ctx.beginPath(); ctx.arc(px, py, 8, 0, Math.PI * 2); ctx.fill(); ctx.stroke();

    ctx.font = "800 11.5px system-ui"; ctx.fillStyle = vCol;
    ctx.fillText(`${L.s4_probe}: ${activeX}% / ${activeY}% -> ${verdict}`, x0, y1 + 38);
  }

  function renderSlide4(ctx, w, h, now, pal, L) {
    const step = state.stepIdx;
    const tAnim = reducedMotion ? 1 : Math.min(1, (now - state.lastStepSwitchMs) / 700);

    if (step === 2) {
      /* Paired 1,000-Learner Bar Comparison */
      const bars = [
        { lbl: DATA.facts.catPairedResults[0], a: 41.32, b: 56.41 },
        { lbl: DATA.facts.catPairedResults[1], a: 42.26, b: 25.20 },
        { lbl: DATA.facts.catPairedResults[2], a: 53.00, b: 61.58 },
        { lbl: DATA.facts.catPairedResults[3], a: 35.49, b: 40.28 }
      ];
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.gold;
      ctx.fillText(L.s5_pairedTitle, 20, 26);
      const maxBW = w - 260;
      bars.forEach((b, i) => {
        const y = 46 + i * 54;
        const name = state.lang === "zh" ? b.lbl.lblZh : state.lang === "en" ? b.lbl.lblEn : b.lbl.lblId;
        ctx.font = "700 11.5px system-ui"; ctx.fillStyle = pal.text;
        ctx.fillText(name, 20, y + 10);
        const bwA = (b.a / 75) * maxBW * tAnim;
        const bwB = (b.b / 75) * maxBW * tAnim;
        roundBox(ctx, 20, y + 16, Math.max(8, bwA), 12, 4, pal.gold);
        roundBox(ctx, 20, y + 31, Math.max(8, bwB), 12, 4, pal.jade);
        ctx.font = "11px system-ui"; ctx.fillStyle = pal.gold;
        ctx.fillText(`A: ${b.a}%`, 28 + bwA, y + 26);
        ctx.fillStyle = pal.jade;
        ctx.fillText(`B: ${b.b}% (${b.lbl.delta})`, 28 + bwB, y + 41);
      });
    } else if (step === 3) {
      /* Coin-Flip Analogy explaining Bayes Optimal Ceiling (AUC = 0.7418) */
      roundBox(ctx, 20, 18, w - 40, h - 36, 10, pal.surface, pal.gold, 1.8);
      ctx.font = "800 13px system-ui"; ctx.fillStyle = pal.gold;
      ctx.fillText(L.s5_aucTitle, 36, 44);
      const bw = (w - 88) / 2;
      roundBox(ctx, 36, 62, bw, h - 98, 8, pal.tintCrimson, pal.crimson);
      ctx.font = "800 12px system-ui"; ctx.fillStyle = pal.crimson;
      ctx.fillText(L.s5_detTitle, 50, 88);
      ctx.font = "11.5px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s5_detL1, 50, 114);
      ctx.fillText(L.s5_detL2, 50, 134);

      roundBox(ctx, 52 + bw, 62, bw, h - 98, 8, pal.tintJade, pal.jade, 2);
      ctx.font = "800 12px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s5_memTitle, 66 + bw, 88);
      ctx.font = "11.5px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s5_memL1, 66 + bw, 114);
      ctx.fillText(L.s5_memL2, 66 + bw, 134);
    } else {
      /* Split Chart: Top = Flow Zone Curve (70-75%), Bottom = 72h Half-Life Forgetting Curve */
      const xL = 56, pw = w - xL - 26;
      const y0 = 20, y1 = h * 0.54, ph = y1 - y0;
      const yFlowTop = y1 - 0.78 * ph, yFlowBot = y1 - 0.68 * ph;

      ctx.fillStyle = pal.tintJade; ctx.fillRect(xL, yFlowTop, pw, yFlowBot - yFlowTop);
      ctx.fillStyle = pal.tintCrimson; ctx.fillRect(xL, y1 - ph * 0.48, pw, ph * 0.48);
      ctx.strokeStyle = pal.borderSoft; ctx.strokeRect(xL, y0, pw, ph);

      ctx.font = "700 11px system-ui";
      ctx.fillStyle = pal.muted; ctx.fillText(L.s5_easy, xL + 10, y0 + 16);
      ctx.fillStyle = pal.jade; ctx.fillText(L.s5_flow, xL + 10, yFlowTop + 14);
      ctx.fillStyle = pal.crimson; ctx.fillText(L.s5_hard, xL + 10, y1 - 10);

      /* Axis captions on top Flow Zone chart */
      ctx.fillStyle = pal.muted;
      ctx.fillText(L.s5_xAxis, xL + pw * 0.25, y1 + 14);
      ctx.save();
      ctx.translate(xL - 10, y0 + ph * 0.72);
      ctx.rotate(-Math.PI / 2);
      ctx.fillText(L.s5_yAxis, 0, 0);
      ctx.restore();

      ctx.strokeStyle = pal.gold; ctx.lineWidth = 2.8;
      ctx.beginPath();
      for (let i = 0; i <= 90; i++) {
        const diff = -2.2 + (i / 90) * 4.4;
        const p = 1 / (1 + Math.exp(1.6 * (diff - state.theta)));
        const x = xL + (i / 90) * pw;
        const y = y1 - p * ph;
        if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
      }
      ctx.stroke();

      const mlDiff = state.theta - Math.log(0.725 / (1 - 0.725)) / 1.6;
      const mlX = xL + Math.max(0.05, Math.min(0.95, (mlDiff + 2.2) / 4.4)) * pw;
      const mlY = y1 - 0.725 * ph;

      const ruleP = 1 / (1 + Math.exp(1.6 * (-0.3 - state.theta)));
      const ruleX = xL + ((-0.3 + 2.2) / 4.4) * pw;
      const ruleY = y1 - ruleP * ph;

      ctx.fillStyle = pal.crimson;
      ctx.beginPath(); ctx.arc(ruleX, ruleY, 7, 0, Math.PI * 2); ctx.fill();
      ctx.font = "700 11px system-ui";
      ctx.fillText(`${L.s5_ruleLbl} (${Math.round(ruleP * 100)}%)`, Math.min(w - 135, ruleX + 10), Math.max(y0 + 18, ruleY - 6));

      ctx.fillStyle = pal.jade; ctx.strokeStyle = pal.surface; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(mlX, mlY, 8, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
      ctx.font = "800 11.5px system-ui";
      ctx.fillText(`${L.s5_mlLbl} (72.5%)`, Math.min(w - 145, mlX + 10), mlY + 4);

      /* Bottom Section: 0h -> 72h Forgetting & Timed Spaced Review Marker */
      const fy0 = y1 + 24, fy1 = h - 14, fh = fy1 - fy0;
      roundBox(ctx, xL, fy0, pw, fh, 8, pal.surface, pal.borderSoft);
      ctx.font = "700 11px system-ui"; ctx.fillStyle = pal.gold;
      ctx.fillText(`${L.s5_retTitle} (${state.elapsedHours}${L.s5_hrUnit}): ${L.s5_retSub}`, xL + 10, fy0 + 16);

      ctx.strokeStyle = pal.jade; ctx.lineWidth = 2.4;
      ctx.beginPath();
      for (let i = 0; i <= 72; i++) {
        const ret = Math.pow(2, -i / 28);
        const rx = xL + 14 + (i / 72) * (pw - 28);
        const ry = fy1 - 8 - ret * (fh - 34);
        if (i === 0) ctx.moveTo(rx, ry); else ctx.lineTo(rx, ry);
      }
      ctx.stroke();

      const curX = xL + 14 + (state.elapsedHours / 72) * (pw - 28);
      const curRet = Math.pow(2, -state.elapsedHours / 28);
      const curY = fy1 - 8 - curRet * (fh - 34);
      ctx.fillStyle = pal.gold;
      ctx.beginPath(); ctx.arc(curX, curY, 6, 0, Math.PI * 2); ctx.fill();
      ctx.font = "700 10.5px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(`${Math.round(curRet * 100)}%`, Math.min(xL + pw - 42, curX + 8), curY + 4);
    }
  }

  function renderSlide5(ctx, w, h, now, pal, L) {
    const tAnim = reducedMotion ? 1 : Math.min(1, (now - state.lastStepSwitchMs) / 700);
    const padL = 20, pw = w - 40;
    const sel = state.whySelectedId;

    if (state.whyDomain === "hanzi") {
      roundBox(ctx, padL, 14, pw, h * 0.48, 10, pal.surface, pal.gold, 1.6);
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.gold;
      ctx.fillText(L.s6_hTitle1, padL + 14, 38);

      const bars = [
        { id: "heavy_cnn", lbl: L.s6_hBar1Lbl, val: 24, txt: L.s6_hBar1Txt, col: pal.crimson },
        { id: "ours_mnet", lbl: L.s6_hBar2Lbl, val: 11, txt: L.s6_hBar2Txt, col: pal.gold },
        { id: "ours_mnet", lbl: L.s6_hBar3Lbl, val: 6.2, txt: L.s6_hBar3Txt, col: pal.jade }
      ];
      bars.forEach((b, i) => {
        const y = 58 + i * 38;
        ctx.font = "700 11.5px system-ui"; ctx.fillStyle = pal.text;
        ctx.fillText(b.lbl, padL + 14, y + 14);
        const maxBarW = Math.max(40, pw - 430);
        const bw = Math.max(10, (b.val / 24) * maxBarW * tAnim);
        roundBox(ctx, padL + 195, y + 2, bw, 16, 4, b.col);
        ctx.font = "11px system-ui"; ctx.fillStyle = b.col;
        ctx.fillText(b.txt, padL + 203 + bw, y + 14);
      });

      roundBox(ctx, padL, h * 0.56, pw, h * 0.40, 10, pal.surface, pal.jade, 1.6);
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s6_hTitle2, padL + 14, h * 0.56 + 24);
      ctx.font = "12px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s6_hBul1, padL + 14, h * 0.56 + 52);
      ctx.fillText(L.s6_hBul2, padL + 14, h * 0.56 + 76);
      ctx.fillText(L.s6_hBul3, padL + 14, h * 0.56 + 100);
    } else if (state.whyDomain === "tone") {
      roundBox(ctx, padL, 14, pw, h * 0.48, 10, pal.surface, pal.crimson, 1.6);
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.crimson;
      ctx.fillText(L.s6_tTitle1, padL + 14, 38);
      const bw = (pw - 42) / 2;
      roundBox(ctx, padL + 14, 54, bw, h * 0.34, 8, pal.tintCrimson, sel === "whisper_stt" ? pal.crimson : pal.borderSoft, 1.8);
      ctx.font = "800 11.5px system-ui"; ctx.fillStyle = pal.crimson;
      ctx.fillText(L.s6_tBox1Title, padL + 26, 74);
      ctx.font = "11.5px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s6_tBox1L1, padL + 26, 98);
      ctx.fillText(L.s6_tBox1L2, padL + 26, 118);

      roundBox(ctx, padL + 28 + bw, 54, bw, h * 0.34, 8, pal.tintJade, pal.jade, 2);
      ctx.font = "800 11.5px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s6_tBox2Title, padL + 40 + bw, 74);
      ctx.font = "11.5px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s6_tBox2L1, padL + 40 + bw, 98);
      ctx.fillText(L.s6_tBox2L2, padL + 40 + bw, 118);

      roundBox(ctx, padL, h * 0.56, pw, h * 0.40, 10, pal.surface, pal.gold, 1.6);
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.gold;
      ctx.fillText(L.s6_tTitle2, padL + 14, h * 0.56 + 24);
      ctx.font = "12px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s6_tBul1, padL + 14, h * 0.56 + 54);
      ctx.fillText(L.s6_tBul2, padL + 14, h * 0.56 + 78);
    } else {
      roundBox(ctx, padL, 14, pw, h * 0.48, 10, pal.surface, pal.gold, 1.6);
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.gold;
      ctx.fillText(L.s6_cTitle1, padL + 14, 38);
      ctx.font = "12px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s6_cBul1, padL + 14, 68);
      ctx.fillText(L.s6_cBul2, padL + 14, 92);
      ctx.fillText(L.s6_cBul3, padL + 14, 116);

      roundBox(ctx, padL, h * 0.56, pw, h * 0.40, 10, pal.surface, pal.jade, 1.8);
      ctx.font = "800 12.5px system-ui"; ctx.fillStyle = pal.jade;
      ctx.fillText(L.s6_cTitle2, padL + 14, h * 0.56 + 24);
      ctx.font = "12px system-ui"; ctx.fillStyle = pal.text;
      ctx.fillText(L.s6_cBul4, padL + 14, h * 0.56 + 52);
      ctx.fillText(L.s6_cBul5, padL + 14, h * 0.56 + 76);
      ctx.fillText(L.s6_cBul6, padL + 14, h * 0.56 + 100);
    }
  }

  /* --------------------------------------------------------------------------
     6. MAIN RENDER LOOP & ACCESSIBLE KEYBOARD SHORTCUTS
     -------------------------------------------------------------------------- */
  function animationLoop(now) {
    if (!reducedMotion && state.playing && now - state.lastStepSwitchMs >= state.stepAutoMs) {
      const maxSteps = DATA.ui[state.lang].slides[state.slideIdx].steps.length;
      setStep((state.stepIdx + 1) % maxSteps, true);
    }

    const pal = getPalette();
    const L = DATA.ui[state.lang].canvas;
    const mainCv = document.getElementById("main-canvas");
    const info = fitCanvas(mainCv);
    if (info) {
      const { ctx, w, h } = info;
      ctx.clearRect(0, 0, w, h);
      if (state.slideIdx === 0) renderSlide0(ctx, w, h, now, pal, L);
      else if (state.slideIdx === 1) renderSlide1(ctx, w, h, now, pal, L);
      else if (state.slideIdx === 2) renderSlide2(ctx, w, h, now, pal, L);
      else if (state.slideIdx === 3) renderSlide3(ctx, w, h, now, pal, L);
      else if (state.slideIdx === 4) renderSlide4(ctx, w, h, now, pal, L);
      else if (state.slideIdx === 5) renderSlide5(ctx, w, h, now, pal, L);
    }

    requestAnimationFrame(animationLoop);
  }

  /* Wire global topbar static buttons */
  document.querySelectorAll(".seg-btn").forEach(btn => {
    btn.onclick = () => setLang(btn.dataset.lang);
  });
  document.getElementById("btn-depth").onclick = toggleDepth;
  document.getElementById("btn-theme").onclick = toggleTheme;
  document.getElementById("btn-notes").onclick = toggleNotes;
  document.getElementById("btn-prev-slide").onclick = prevSlide;
  document.getElementById("btn-next-slide").onclick = nextSlide;
  document.getElementById("btn-prev-step").onclick = prevStep;
  document.getElementById("btn-next-step").onclick = nextStep;
  document.getElementById("btn-play").onclick = togglePlay;

  window.addEventListener("keydown", e => {
    const tag = e.target && e.target.tagName ? e.target.tagName.toLowerCase() : "";
    if (tag === "input" && e.target.type === "range") {
      if (e.key === "ArrowLeft" || e.key === "ArrowRight") return;
    }
    if (e.key === "ArrowRight") nextSlide();
    else if (e.key === "ArrowLeft") prevSlide();
    else if (e.key === " " && tag !== "button") { e.preventDefault(); togglePlay(); }
    else if (e.key === "n" || e.key === "N") toggleNotes();
    else if (e.key === "t" || e.key === "T") toggleTheme();
    else if (e.key === "d" || e.key === "D") toggleDepth();
    else if (["1", "2", "3", "4"].includes(e.key)) setStep(parseInt(e.key, 10) - 1, false);
  });

  renderTopControls();
  mountSlideBody();
  requestAnimationFrame(animationLoop);
})();
