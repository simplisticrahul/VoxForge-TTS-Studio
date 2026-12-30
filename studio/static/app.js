/* VoxForge TTS Studio — Interactive Client Logic */

const state = {
  meta: null,
  templates: [],
  script: null,
  expandedSegs: new Set([0]),
  currentJob: null,
  isPlaying: false,
  syncLock: false,
  voicesCache: [],
};

const $ = (id) => document.getElementById(id);
const audioEl = $("audio-player");
const canvas = $("waveform-canvas");
const ctx = canvas.getContext("2d");

let toastTimer = null;
function toast(msg, isError = false) {
  const el = $("toast");
  el.textContent = msg;
  el.className = "toast show" + (isError ? " err" : "");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("show"), 3600);
}

function setStatus(kind, msg) {
  const strip = $("json-status");
  strip.className = `status-strip ${kind}`;
  $("json-status-text").textContent = msg;
}

function formatTime(s) {
  if (!Number.isFinite(s) || s < 0) s = 0;
  const mins = Math.floor(s / 60);
  const secs = s % 60;
  return `${String(mins).padStart(2, "0")}:${secs.toFixed(1).padStart(4, "0")}`;
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function writeScriptToEditor(scriptObj) {
  state.script = scriptObj;
  state.syncLock = true;
  $("json-editor").value = JSON.stringify(scriptObj, null, 2);
  state.syncLock = false;
  $("seg-count").textContent = (scriptObj.segments || []).length;
}

function ensureScriptDefaults(obj) {
  const s = structuredClone(obj);
  if (!s.defaults) s.defaults = { engine: "kokoro", voice: "af_heart", expression: "neutral", intensity: 0.85, speed: 1.0, pause_after_ms: 350 };
  if (!s.cast) s.cast = {};
  if (!s.ambience) s.ambience = { preset: "none", volume_db: -25, ducking_db: -6 };
  if (!s.mastering) s.mastering = { sample_rate: 44100, channels: 2, format: "wav", target_lufs: -16, normalize_loudness: true, de_ess: true, master_eq: true, generate_subtitles: true };
  if (!Array.isArray(s.segments)) s.segments = [];
  return s;
}

async function fetchJson(url, opts = {}) {
  const res = await fetch(url, {
    headers: { "Content-Type": "application/json", ...(opts.headers || {}) },
    ...opts,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(data.detail || data.error || `HTTP ${res.status}`);
  }
  return data;
}

/* ---------- Navigation ---------- */
document.querySelectorAll(".nav-tab").forEach((btn) => {
  btn.addEventListener("click", () => {
    const tab = btn.dataset.tab;
    document.querySelectorAll(".nav-tab").forEach((b) => b.classList.toggle("active", b === btn));
    document.querySelectorAll(".view-panel").forEach((p) => p.classList.toggle("active", p.id === `view-${tab}`));
    if (tab === "engines") loadVoices();
    if (tab === "history") loadHistory();
  });
});

document.querySelectorAll(".subtab").forEach((btn) => {
  btn.addEventListener("click", () => {
    const sub = btn.dataset.subtab;
    document.querySelectorAll(".subtab").forEach((b) => b.classList.toggle("active", b === btn));
    $("subtab-segments").classList.toggle("hidden", sub !== "segments");
    $("subtab-master").classList.toggle("hidden", sub !== "master");
    if (sub === "master") renderMasterControls();
  });
});

/* ---------- Initialization ---------- */
async function init() {
  try {
    const [metaData, tmplData] = await Promise.all([
      fetchJson("/api/meta"),
      fetchJson("/api/templates"),
    ]);
    state.meta = metaData;
    state.templates = tmplData.templates || [];
    populateMetaSelects();
    renderEnginesGrid();
    populateTemplateDropdown();

    if (state.templates.length > 0) {
      loadTemplate(state.templates[0]);
    }
    buildPrompt();
    drawWaveform([], 0);
  } catch (err) {
    setStatus("err", `Failed to initialize studio: ${err.message}`);
  }
}

function populateMetaSelects() {
  const engineOpts = (includeAuto = true) => {
    const list = state.meta.engines || [];
    return (includeAuto ? `<option value="auto">auto (best available)</option>` : "") +
      list.map((e) => `<option value="${e.id}">${escapeHtml(e.id)} — ${e.available ? "ready" : "setup"}</option>`).join("");
  };
  $("def-engine").innerHTML = engineOpts(true);
  $("lp-engine").innerHTML = (state.meta.engines || [])
    .map((e) => `<option value="${e.id}" ${e.id === "kokoro" ? "selected" : ""}>${escapeHtml(e.name)}</option>`)
    .join("") + `<option value="auto">Auto (Best Available)</option>`;
  $("voice-filter-engine").innerHTML = `<option value="all">All ready engines</option>` +
    (state.meta.engines || []).map((e) => `<option value="${e.id}">${escapeHtml(e.name)}</option>`).join("");
  $("amb-preset").innerHTML = (state.meta.ambience_presets || [])
    .map((p) => `<option value="${p}">${p.replace(/_/g, " ")}</option>`).join("");
}

function populateTemplateDropdown() {
  const sel = $("template-select");
  sel.innerHTML = `<option value="">Load template…</option>` +
    state.templates.map((t) => `<option value="${t.id}">${escapeHtml(t.title)}</option>`).join("");
  sel.addEventListener("change", () => {
    const chosen = state.templates.find((t) => t.id === sel.value);
    if (chosen) {
      loadTemplate(chosen);
      toast(`Loaded "${chosen.title}"`);
    }
    sel.value = "";
  });
}

function loadTemplate(tmpl) {
  const script = ensureScriptDefaults(tmpl.script);
  state.expandedSegs = new Set([0]);
  writeScriptToEditor(script);
  renderSegments();
  renderMasterControls();
  setStatus("ok", `Loaded "${script.title}" (${script.segments.length} segments).`);
}

/* ---------- Segment Timeline Inspector ---------- */
function renderSegments() {
  const list = $("segment-list");
  if (!state.script) {
    list.innerHTML = "";
    return;
  }
  const segs = state.script.segments || [];
  $("seg-count").textContent = segs.length;
  const castIds = Object.keys(state.script.cast || {});
  if (!castIds.includes("narrator")) castIds.unshift("narrator");

  const exprOptions = (current) => (state.meta?.expressions || [])
    .map((e) => `<option value="${e.name}" ${e.name === current ? "selected" : ""}>${escapeHtml(e.label)}</option>`)
    .join("");
  const contourOptions = (current) => (state.meta?.pitch_contours || [])
    .map((c) => `<option value="${c}" ${c === (current || "auto") ? "selected" : ""}>${c.replace(/_/g, " ")}</option>`)
    .join("");
  const scOptions = (current) => `<option value="">preset default</option>` + (state.meta?.speed_contours || [])
    .map((c) => `<option value="${c}" ${c === current ? "selected" : ""}>${c.replace(/_/g, " ")}</option>`)
    .join("");
  const cueOptions = (current) => (state.meta?.vocal_cues || [])
    .map((c) => `<option value="${c}" ${c === (current || "none") ? "selected" : ""}>${c.replace(/_/g, " ")}</option>`)
    .join("");
  const revOptions = (current) => `<option value="">preset default</option>` + (state.meta?.reverb_presets || [])
    .map((r) => `<option value="${r}" ${r === current ? "selected" : ""}>${r}</option>`)
    .join("");
  const engOptions = (current) => `<option value="">cast/default</option>` + (state.meta?.engines || [])
    .map((e) => `<option value="${e.id}" ${e.id === current ? "selected" : ""}>${e.id}</option>`)
    .join("");

  list.innerHTML = segs.map((seg, idx) => {
    const expanded = state.expandedSegs.has(idx);
    const eff = seg.effects || {};
    const pitch = Number(seg.pitch_shift_semitones || 0);
    const formant = Number(seg.formant_shift_semitones || 0);
    const spd = Number(seg.speed ?? 1.0);
    const inten = Number(seg.intensity ?? 0.85);
    const pan = Number(eff.pan || 0);
    const pauseAfter = seg.pause_after_ms ?? state.script.defaults?.pause_after_ms ?? 350;
    const speakerOpts = Array.from(new Set([...castIds, seg.speaker || "narrator"]))
      .map((cid) => `<option value="${escapeHtml(cid)}" ${cid === seg.speaker ? "selected" : ""}>${escapeHtml(cid)}</option>`)
      .join("");

    return `
      <article class="segment-card ${expanded ? "expanded" : ""}" data-idx="${idx}">
        <div class="seg-head" data-action="toggle">
          <span class="seg-index">${String(idx + 1).padStart(2, "0")}</span>
          <span class="seg-speaker">${escapeHtml(seg.speaker || "narrator")}</span>
          <span class="seg-expr">${escapeHtml(seg.expression || "neutral")}</span>
          <span class="seg-preview-text">${escapeHtml(seg.text || "")}</span>
          <span class="seg-metrics">${pitch >= 0 ? "+" : ""}${pitch.toFixed(1)}st · ${spd.toFixed(2)}x</span>
          <div class="seg-actions">
            <button class="btn btn-ghost btn-sm" data-action="preview" title="Audition this line">▶</button>
            <button class="btn btn-ghost btn-sm" data-action="up" ${idx === 0 ? "disabled" : ""} title="Move up">↑</button>
            <button class="btn btn-ghost btn-sm" data-action="down" ${idx === segs.length - 1 ? "disabled" : ""} title="Move down">↓</button>
            <button class="btn btn-ghost btn-sm btn-danger" data-action="del" title="Remove segment">✕</button>
          </div>
        </div>
        <div class="seg-body">
          <div class="field">
            <label>Narration Text <span class="val-readout">supports [pause:400] &amp; *emphasis*</span></label>
            <textarea data-field="text">${escapeHtml(seg.text || "")}</textarea>
          </div>
          <div class="field-grid">
            <div class="field">
              <label>Speaker</label>
              <select data-field="speaker">${speakerOpts}</select>
            </div>
            <div class="field">
              <label>Expression Preset</label>
              <select data-field="expression">${exprOptions(seg.expression || "neutral")}</select>
            </div>
            <div class="field">
              <label>Intensity <span class="val-readout">${Math.round(inten * 100)}%</span></label>
              <input type="range" data-field="intensity" min="0" max="1.5" step="0.05" value="${inten}" />
            </div>
            <div class="field">
              <label>Engine Override</label>
              <select data-field="engine">${engOptions(seg.engine || "")}</select>
            </div>
            <div class="field">
              <label>Voice Override</label>
              <input type="text" data-field="voice" value="${escapeHtml(seg.voice || "")}" placeholder="cast default" />
            </div>
          </div>
          <div class="field-grid">
            <div class="field">
              <label>Pitch Shift <span class="val-readout">${pitch >= 0 ? "+" : ""}${pitch.toFixed(1)} st</span></label>
              <input type="range" data-field="pitch_shift_semitones" min="-12" max="12" step="0.1" value="${pitch}" />
            </div>
            <div class="field">
              <label>Formant Shift <span class="val-readout">${formant >= 0 ? "+" : ""}${formant.toFixed(1)} st</span></label>
              <input type="range" data-field="formant_shift_semitones" min="-6" max="6" step="0.1" value="${formant}" />
            </div>
            <div class="field">
              <label>Speed <span class="val-readout">${spd.toFixed(2)}x</span></label>
              <input type="range" data-field="speed" min="0.5" max="2.0" step="0.02" value="${spd}" />
            </div>
            <div class="field">
              <label>Pitch Contour</label>
              <select data-field="pitch_contour">${contourOptions(seg.pitch_contour)}</select>
            </div>
            <div class="field">
              <label>Speed Contour</label>
              <select data-field="speed_contour">${scOptions(seg.speed_contour || "")}</select>
            </div>
          </div>
          <div class="field-grid">
            <div class="field">
              <label>Pause Before (ms)</label>
              <input type="number" data-field="pause_before_ms" min="0" max="10000" step="50" value="${seg.pause_before_ms ?? 0}" />
            </div>
            <div class="field">
              <label>Pause After (ms)</label>
              <input type="number" data-field="pause_after_ms" min="0" max="10000" step="50" value="${pauseAfter}" />
            </div>
            <div class="field">
              <label>Vocal Cue</label>
              <select data-field="vocal_cue">${cueOptions(seg.vocal_cue)}</select>
            </div>
            <div class="field">
              <label>Reverb Space</label>
              <select data-eff="reverb">${revOptions(eff.reverb || "")}</select>
            </div>
            <div class="field">
              <label>Stereo Pan <span class="val-readout">${pan === 0 ? "C" : (pan < 0 ? `L${Math.round(-pan * 100)}` : `R${Math.round(pan * 100)}`)}</span></label>
              <input type="range" data-eff="pan" min="-1" max="1" step="0.05" value="${pan}" />
            </div>
          </div>
          <div class="toggle-row">
            <label class="chip-toggle ${eff.whisper ? "on" : ""}"><input type="checkbox" data-eff="whisper" ${eff.whisper ? "checked" : ""} /> Whisper</label>
            <label class="chip-toggle ${eff.telephone ? "on" : ""}"><input type="checkbox" data-eff="telephone" ${eff.telephone ? "checked" : ""} /> Telephone</label>
            <label class="chip-toggle ${eff.radio ? "on" : ""}"><input type="checkbox" data-eff="radio" ${eff.radio ? "checked" : ""} /> Radio</label>
            <input type="text" data-field="direction" value="${escapeHtml(seg.direction || "")}" placeholder="Acting direction (for OpenAI/Azure/ElevenLabs)…" style="flex: 1; min-width: 180px;" />
            <button class="btn btn-sm" data-action="preview">▶ Audition Line</button>
          </div>
        </div>
      </article>`;
  }).join("");

  bindSegmentEvents();
}

function bindSegmentEvents() {
  document.querySelectorAll(".segment-card").forEach((card) => {
    const idx = Number(card.dataset.idx);
    const seg = state.script.segments[idx];

    card.querySelectorAll("[data-action]").forEach((btn) => {
      btn.addEventListener("click", (e) => {
        e.stopPropagation();
        const act = btn.dataset.action;
        if (act === "toggle") {
          if (state.expandedSegs.has(idx)) state.expandedSegs.delete(idx);
          else state.expandedSegs.add(idx);
          card.classList.toggle("expanded");
        } else if (act === "del") {
          if (state.script.segments.length <= 1) return toast("Script must keep at least 1 segment.", true);
          state.script.segments.splice(idx, 1);
          state.expandedSegs.clear();
          writeScriptToEditor(state.script);
          renderSegments();
        } else if (act === "up" && idx > 0) {
          [state.script.segments[idx - 1], state.script.segments[idx]] = [state.script.segments[idx], state.script.segments[idx - 1]];
          state.expandedSegs = new Set([idx - 1]);
          writeScriptToEditor(state.script);
          renderSegments();
        } else if (act === "down" && idx < state.script.segments.length - 1) {
          [state.script.segments[idx + 1], state.script.segments[idx]] = [state.script.segments[idx], state.script.segments[idx + 1]];
          state.expandedSegs = new Set([idx + 1]);
          writeScriptToEditor(state.script);
          renderSegments();
        } else if (act === "preview") {
          previewSegment(idx);
        }
      });
    });

    card.querySelectorAll("[data-field]").forEach((el) => {
      el.addEventListener("input", () => {
        const f = el.dataset.field;
        let val = el.value;
        if (["intensity", "pitch_shift_semitones", "formant_shift_semitones", "speed"].includes(f)) {
          val = parseFloat(val);
        } else if (["pause_before_ms", "pause_after_ms"].includes(f)) {
          val = parseInt(val || "0", 10);
        } else if (val === "" && ["engine", "voice", "speed_contour", "direction"].includes(f)) {
          delete seg[f];
          writeScriptToEditor(state.script);
          return;
        }
        seg[f] = val;
        writeScriptToEditor(state.script);
        // Update live card header readouts without losing focus
        const readout = el.closest(".field")?.querySelector(".val-readout");
        if (readout) {
          if (f === "intensity") readout.textContent = `${Math.round(val * 100)}%`;
          if (f === "pitch_shift_semitones") readout.textContent = `${val >= 0 ? "+" : ""}${val.toFixed(1)} st`;
          if (f === "formant_shift_semitones") readout.textContent = `${val >= 0 ? "+" : ""}${val.toFixed(1)} st`;
          if (f === "speed") readout.textContent = `${val.toFixed(2)}x`;
        }
        if (f === "text") card.querySelector(".seg-preview-text").textContent = val;
        if (f === "speaker") card.querySelector(".seg-speaker").textContent = val;
        if (f === "expression") card.querySelector(".seg-expr").textContent = val;
        const p = Number(seg.pitch_shift_semitones || 0);
        const sp = Number(seg.speed ?? 1.0);
        card.querySelector(".seg-metrics").textContent = `${p >= 0 ? "+" : ""}${p.toFixed(1)}st · ${sp.toFixed(2)}x`;
      });
    });

    card.querySelectorAll("[data-eff]").forEach((el) => {
      el.addEventListener("input", () => {
        if (!seg.effects) seg.effects = {};
        const k = el.dataset.eff;
        if (el.type === "checkbox") {
          seg.effects[k] = el.checked;
          el.closest(".chip-toggle")?.classList.toggle("on", el.checked);
        } else if (k === "pan") {
          const v = parseFloat(el.value);
          seg.effects.pan = v;
          const ro = el.closest(".field")?.querySelector(".val-readout");
          if (ro) ro.textContent = v === 0 ? "C" : (v < 0 ? `L${Math.round(-v * 100)}` : `R${Math.round(v * 100)}`);
        } else if (el.value === "") {
          delete seg.effects[k];
        } else {
          seg.effects[k] = el.value;
        }
        writeScriptToEditor(state.script);
      });
    });
  });
}

/* ---------- Cast & Mastering Controls ---------- */
function renderMasterControls() {
  if (!state.script) return;
  const s = state.script;
  $("meta-title").value = s.title || "";
  $("meta-language").value = s.language || "en-US";
  $("def-engine").value = s.defaults?.engine || "kokoro";
  $("def-voice").value = s.defaults?.voice || "af_heart";

  $("amb-preset").value = s.ambience?.preset || "none";
  $("amb-vol").value = s.ambience?.volume_db ?? -25;
  $("amb-vol-val").textContent = `${$("amb-vol").value} dB`;
  $("amb-duck").value = s.ambience?.ducking_db ?? -6;
  $("amb-duck-val").textContent = `${$("amb-duck").value} dB`;

  $("mast-format").value = s.mastering?.format || "wav";
  $("mast-sr").value = String(s.mastering?.sample_rate || 44100);
  $("mast-ch").value = String(s.mastering?.channels || 2);
  $("mast-lufs").value = s.mastering?.target_lufs ?? -16;
  $("mast-lufs-val").textContent = `${$("mast-lufs").value} LUFS`;
  $("mast-norm").checked = s.mastering?.normalize_loudness !== false;
  $("mast-deess").checked = s.mastering?.de_ess !== false;
  $("mast-eq").checked = s.mastering?.master_eq !== false;
  $("mast-srt").checked = s.mastering?.generate_subtitles !== false;

  const castList = $("cast-list");
  const castEntries = Object.entries(s.cast || {});
  const engOpts = (cur) => (state.meta?.engines || [])
    .map((e) => `<option value="${e.id}" ${e.id === cur ? "selected" : ""}>${e.id}</option>`).join("") +
    `<option value="auto" ${cur === "auto" ? "selected" : ""}>auto</option>`;

  castList.innerHTML = castEntries.map(([cid, cv]) => `
    <div class="cast-item" data-cid="${escapeHtml(cid)}">
      <div class="section-header" style="margin-bottom: 8px;">
        <strong class="mono" style="color: var(--accent);">${escapeHtml(cid)}</strong>
        <button class="btn btn-ghost btn-sm btn-danger" data-cast-del="${escapeHtml(cid)}">Remove</button>
      </div>
      <div class="field-grid">
        <div class="field">
          <label>Engine</label>
          <select data-cast-field="engine">${engOpts(cv.engine || "kokoro")}</select>
        </div>
        <div class="field">
          <label>Voice (blend w/ +)</label>
          <input type="text" data-cast-field="voice" value="${escapeHtml(cv.voice || "")}" placeholder="0.6*af_heart+0.4*af_bella" />
        </div>
        <div class="field">
          <label>Base Pitch (st)</label>
          <input type="number" data-cast-field="base_pitch_shift" step="0.1" min="-12" max="12" value="${cv.base_pitch_shift ?? 0}" />
        </div>
        <div class="field">
          <label>Base Speed</label>
          <input type="number" data-cast-field="base_speed" step="0.02" min="0.5" max="2" value="${cv.base_speed ?? 1.0}" />
        </div>
        <div class="field">
          <label>Default Pan</label>
          <input type="number" data-cast-field="default_pan" step="0.05" min="-1" max="1" value="${cv.default_pan ?? 0}" />
        </div>
      </div>
    </div>`).join("") || `<p style="color: var(--text-muted); margin: 0;">No cast members defined yet.</p>`;

  castList.querySelectorAll("[data-cast-del]").forEach((btn) => {
    btn.addEventListener("click", () => {
      delete state.script.cast[btn.dataset.castDel];
      writeScriptToEditor(state.script);
      renderMasterControls();
      renderSegments();
    });
  });
  castList.querySelectorAll(".cast-item").forEach((item) => {
    const cid = item.dataset.cid;
    item.querySelectorAll("[data-cast-field]").forEach((el) => {
      el.addEventListener("input", () => {
        const f = el.dataset.castField;
        const val = ["base_pitch_shift", "base_speed", "default_pan"].includes(f) ? parseFloat(el.value || "0") : el.value;
        state.script.cast[cid][f] = val;
        writeScriptToEditor(state.script);
      });
    });
  });
}

[
  ["meta-title", (s, v) => (s.title = v)],
  ["meta-language", (s, v) => (s.language = v)],
  ["def-engine", (s, v) => (s.defaults.engine = v)],
  ["def-voice", (s, v) => (s.defaults.voice = v)],
  ["amb-preset", (s, v) => (s.ambience.preset = v)],
  ["amb-vol", (s, v) => { s.ambience.volume_db = parseFloat(v); $("amb-vol-val").textContent = `${v} dB`; }],
  ["amb-duck", (s, v) => { s.ambience.ducking_db = parseFloat(v); $("amb-duck-val").textContent = `${v} dB`; }],
  ["mast-format", (s, v) => (s.mastering.format = v)],
  ["mast-sr", (s, v) => (s.mastering.sample_rate = parseInt(v, 10))],
  ["mast-ch", (s, v) => (s.mastering.channels = parseInt(v, 10))],
  ["mast-lufs", (s, v) => { s.mastering.target_lufs = parseFloat(v); $("mast-lufs-val").textContent = `${v} LUFS`; }],
  ["mast-norm", (s, _, el) => (s.mastering.normalize_loudness = el.checked)],
  ["mast-deess", (s, _, el) => (s.mastering.de_ess = el.checked)],
  ["mast-eq", (s, _, el) => (s.mastering.master_eq = el.checked)],
  ["mast-srt", (s, _, el) => (s.mastering.generate_subtitles = el.checked)],
].forEach(([id, updater]) => {
  $(id).addEventListener("input", (e) => {
    if (!state.script) return;
    updater(state.script, e.target.value, e.target);
    writeScriptToEditor(state.script);
  });
});

$("btn-add-cast").addEventListener("click", () => {
  if (!state.script) return;
  const name = prompt("New speaker ID (lowercase, e.g. villain, cohost):");
  if (!name) return;
  const cid = name.trim().toLowerCase().replace(/[^a-z0-9_-]/g, "_");
  if (!cid) return;
  state.script.cast[cid] = {
    name: name.trim(),
    engine: state.script.defaults?.engine || "kokoro",
    voice: "am_adam",
    base_pitch_shift: 0,
    base_speed: 1.0,
    base_expression: "neutral",
    eq_profile: "studio",
    reverb_preset: "studio",
    default_pan: 0,
  };
  writeScriptToEditor(state.script);
  renderMasterControls();
  renderSegments();
});

$("btn-add-segment").addEventListener("click", () => {
  if (!state.script) return;
  const nextIdx = state.script.segments.length + 1;
  state.script.segments.push({
    id: `seg_${String(nextIdx).padStart(3, "0")}`,
    speaker: Object.keys(state.script.cast || {})[0] || "narrator",
    text: "Enter your next narrated line with expression.",
    expression: "storyteller",
    intensity: 0.85,
    pitch_shift_semitones: 0,
    formant_shift_semitones: 0,
    pitch_contour: "auto",
    speed: 1.0,
    pause_before_ms: 0,
    pause_after_ms: 400,
    vocal_cue: "none",
    effects: {},
  });
  state.expandedSegs = new Set([state.script.segments.length - 1]);
  writeScriptToEditor(state.script);
  renderSegments();
  $("subtab-btn-segments").click();
});

/* ---------- Raw JSON Editing & Validation ---------- */
let parseTimer = null;
$("json-editor").addEventListener("input", () => {
  if (state.syncLock) return;
  clearTimeout(parseTimer);
  parseTimer = setTimeout(() => {
    try {
      const parsed = JSON.parse($("json-editor").value);
      if (parsed && Array.isArray(parsed.segments)) {
        state.script = ensureScriptDefaults(parsed);
        renderSegments();
        setStatus("ok", `Valid JSON (${state.script.segments.length} segments).`);
      }
    } catch {
      setStatus("warn", "Draft edited — click 'Validate & Repair' to fix fences, comments, or shorthand keys.");
    }
  }, 450);
});

$("btn-validate").addEventListener("click", async () => {
  try {
    const data = await fetchJson("/api/validate", {
      method: "POST",
      body: JSON.stringify({ raw_json: $("json-editor").value }),
    });
    state.script = ensureScriptDefaults(data.script);
    writeScriptToEditor(state.script);
    renderSegments();
    renderMasterControls();
    const w = data.warnings || [];
    if (w.length > 0) {
      setStatus("warn", `Validated & auto-repaired (${w.length} adjustments): ${w[0]}`);
      toast(`Auto-repaired ${w.length} LLM formatting quirk(s)!`);
    } else {
      setStatus("ok", `Schema valid — "${state.script.title}" (${state.script.segments.length} segments).`);
      toast("JSON script is valid.");
    }
  } catch (err) {
    setStatus("err", err.message);
    toast(err.message, true);
  }
});

$("btn-format-json").addEventListener("click", () => {
  try {
    const obj = JSON.parse($("json-editor").value);
    $("json-editor").value = JSON.stringify(obj, null, 2);
  } catch {
    $("btn-validate").click();
  }
});

$("btn-copy-json").addEventListener("click", async () => {
  await navigator.clipboard.writeText($("json-editor").value);
  toast("Copied JSON script to clipboard.");
});

$("btn-download-json").addEventListener("click", () => {
  const blob = new Blob([$("json-editor").value], { type: "application/json" });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  const slug = (state.script?.title || "voxforge_script").toLowerCase().replace(/[^a-z0-9]+/g, "_");
  a.download = `${slug}.json`;
  a.click();
});

$("btn-import-json").addEventListener("click", () => $("file-import-json").click());
$("file-import-json").addEventListener("change", async (e) => {
  const file = e.target.files?.[0];
  if (!file) return;
  $("json-editor").value = await file.text();
  e.target.value = "";
  $("btn-validate").click();
});

/* ---------- Rendering & Preview ---------- */
async function renderFull() {
  const btn = $("btn-render");
  const label = $("render-btn-label");
  btn.disabled = true;
  label.textContent = "Rendering…";
  setStatus("warn", "Synthesizing voices, applying Rubberband R3 prosody & mastering…");
  try {
    const data = await fetchJson("/api/render", {
      method: "POST",
      body: JSON.stringify({ raw_json: $("json-editor").value }),
    });
    loadRenderedJob(data);
    setStatus("ok", `Rendered "${data.title}" in ${data.render_time_s}s (${data.stats.duration_s}s audio).` + (data.warnings?.length ? ` · ${data.warnings.length} notice(s)` : ""));
    toast(`Render complete (${data.stats.duration_s}s, ${data.format.toUpperCase()})`);
  } catch (err) {
    setStatus("err", err.message);
    toast(err.message, true);
  } finally {
    btn.disabled = false;
    label.textContent = "Render Audio";
  }
}

async function previewSegment(idx) {
  setStatus("warn", `Auditioning segment #${idx + 1}…`);
  try {
    const data = await fetchJson("/api/preview", {
      method: "POST",
      body: JSON.stringify({ raw_json: $("json-editor").value, segment_index: idx }),
    });
    data.title = `Preview · Line ${idx + 1} (${data.segments[0]?.expression || ""})`;
    loadRenderedJob(data, true);
    setStatus("ok", `Auditioned line ${idx + 1} (${data.stats.duration_s}s, pitch ${data.segments[0]?.applied_pitch_st}st, speed ${data.segments[0]?.applied_speed}x).`);
  } catch (err) {
    toast(err.message, true);
    setStatus("err", err.message);
  }
}

function loadRenderedJob(job, autoplay = true) {
  state.currentJob = job;
  audioEl.src = `${job.audio_url}?t=${Date.now()}`;
  $("btn-play-pause").disabled = false;
  $("transport-title").textContent = job.title;
  $("transport-time").textContent = `00:00.0 / ${formatTime(job.stats.duration_s)}`;
  $("wave-stats").textContent = `${job.stats.sample_rate / 1000} kHz · ${job.stats.channels === 2 ? "Stereo" : "Mono"} · Peak ${job.stats.peak_db} dB · ~${job.stats.approx_lufs} LUFS · Rendered in ${job.render_time_s}s`;
  $("wave-active-seg").textContent = job.warnings?.length ? `${job.warnings.length} fallback/repair notice(s)` : `${job.segments.length} line(s)`;

  const setDl = (id, url, label) => {
    const el = $(id);
    if (url) {
      el.href = url;
      el.classList.remove("disabled");
      el.style.pointerEvents = "";
      el.style.opacity = "";
      if (label) el.textContent = label;
    } else {
      el.removeAttribute("href");
      el.classList.add("disabled");
      el.style.pointerEvents = "none";
      el.style.opacity = "0.45";
    }
  };
  setDl("dl-audio", job.audio_url, job.format.toUpperCase());
  setDl("dl-srt", job.srt_url, "SRT");
  setDl("dl-vtt", job.vtt_url, "VTT");
  setDl("dl-manifest", job.manifest_url, "Manifest");

  drawWaveform(job.waveform || [], 0);
  if (autoplay) {
    audioEl.play().catch(() => {});
  }
}

$("btn-render").addEventListener("click", renderFull);
document.addEventListener("keydown", (e) => {
  if ((e.ctrlKey || e.metaKey) && e.key === "Enter") {
    e.preventDefault();
    renderFull();
  }
});

/* ---------- Audio Transport & Waveform Canvas ---------- */
function drawWaveform(peaks, progress) {
  const dpr = window.devicePixelRatio || 1;
  const w = canvas.clientWidth || 700;
  const h = canvas.clientHeight || 44;
  canvas.width = w * dpr;
  canvas.height = h * dpr;
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, w, h);

  // Subtle segment markers if job loaded
  if (state.currentJob && state.currentJob.stats?.duration_s > 0) {
    const dur = state.currentJob.stats.duration_s;
    state.currentJob.segments.forEach((seg, i) => {
      const x = (seg.start_s / dur) * w;
      if (i > 0) {
        ctx.strokeStyle = "rgba(255,248,235,0.12)";
        ctx.beginPath();
        ctx.moveTo(x, 0);
        ctx.lineTo(x, h);
        ctx.stroke();
      }
    });
  }

  const bars = peaks.length || 120;
  const gap = 2;
  const barW = Math.max(1.5, (w - gap * (bars - 1)) / bars);
  const mid = h / 2;

  for (let i = 0; i < bars; i++) {
    const p = peaks.length ? peaks[i] : 0.08 + 0.04 * Math.sin(i * 0.28);
    const barH = Math.max(2, p * (h - 10));
    const x = i * (barW + gap);
    const played = i / bars <= progress;
    ctx.fillStyle = peaks.length ? (played ? "#e59a3c" : "rgba(242,237,227,0.24)") : "rgba(242,237,227,0.09)";
    ctx.fillRect(x, mid - barH / 2, barW, barH);
  }

  if (peaks.length && progress > 0) {
    const px = progress * w;
    ctx.fillStyle = "#f4c27f";
    ctx.fillRect(px - 1, 0, 2, h);
  }
}

$("btn-play-pause").addEventListener("click", () => {
  if (!state.currentJob) return;
  if (audioEl.paused) audioEl.play();
  else audioEl.pause();
});

audioEl.addEventListener("play", () => {
  state.isPlaying = true;
  $("icon-play").classList.add("hidden");
  $("icon-pause").classList.remove("hidden");
});

audioEl.addEventListener("pause", () => {
  state.isPlaying = false;
  $("icon-play").classList.remove("hidden");
  $("icon-pause").classList.add("hidden");
});

audioEl.addEventListener("timeupdate", () => {
  const dur = audioEl.duration || state.currentJob?.stats?.duration_s || 0;
  const cur = audioEl.currentTime || 0;
  const prog = dur > 0 ? cur / dur : 0;
  $("transport-time").textContent = `${formatTime(cur)} / ${formatTime(dur)}`;
  drawWaveform(state.currentJob?.waveform || [], prog);
  if (state.currentJob) {
    const active = state.currentJob.segments.find((s) => cur >= s.start_s && cur <= s.end_s);
    if (active) {
      $("wave-active-seg").textContent = `${active.speaker} · ${active.expression} · ${active.applied_pitch_st >= 0 ? "+" : ""}${active.applied_pitch_st}st · ${active.applied_speed}x`;
    }
  }
});

canvas.addEventListener("click", (e) => {
  if (!state.currentJob || !audioEl.duration) return;
  const rect = canvas.getBoundingClientRect();
  const frac = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
  audioEl.currentTime = frac * audioEl.duration;
});

/* ---------- LLM Prompt Builder ---------- */
async function buildPrompt() {
  try {
    const data = await fetchJson("/api/llm-prompt", {
      method: "POST",
      body: JSON.stringify({
        topic: $("lp-topic").value,
        style: $("lp-style").value,
        target_engine: $("lp-engine").value || "kokoro",
        language: $("lp-lang").value || "en-US",
        speakers: parseInt($("lp-speakers").value || "2", 10),
        duration_hint: $("lp-duration").value || "60 seconds",
        include_ambience: $("lp-ambience").checked,
      }),
    });
    $("lp-output").value = data.prompt;
  } catch (err) {
    toast(err.message, true);
  }
}

$("btn-build-prompt").addEventListener("click", buildPrompt);
$("btn-copy-prompt").addEventListener("click", async () => {
  await navigator.clipboard.writeText($("lp-output").value);
  toast("Prompt copied! Paste into ChatGPT, Claude, Gemini, or any LLM.");
});

/* ---------- Engines & Voices ---------- */
function renderEnginesGrid() {
  const grid = $("engines-grid");
  grid.innerHTML = (state.meta?.engines || []).map((e) => `
    <div class="engine-card">
      <div class="engine-card-top">
        <div>
          <h4>${escapeHtml(e.name)}</h4>
          <span class="engine-id">${escapeHtml(e.id)} · ${escapeHtml(e.mode)}</span>
        </div>
        <span class="status-tag ${e.available ? "ready" : "setup"}">${e.available ? "Ready" : "Setup"}</span>
      </div>
      <p class="engine-desc">${escapeHtml(e.description)}</p>
      <div class="engine-meta">${escapeHtml(e.status)}${e.supports_voice_blending ? " · Voice blending" : ""}${e.supports_native_expression ? " · Native style hints" : ""}</div>
    </div>`).join("");
}

async function loadVoices() {
  const engine = $("voice-filter-engine").value || "all";
  const lang = $("voice-filter-lang").value.trim();
  const qs = new URLSearchParams();
  if (engine) qs.set("engine", engine);
  if (lang) qs.set("language", lang);
  try {
    const data = await fetchJson(`/api/voices?${qs.toString()}`);
    const voices = data.voices || [];
    $("voice-count").textContent = voices.length;
    $("voices-tbody").innerHTML = voices.slice(0, 120).map((v) => `
      <tr>
        <td class="mono">${escapeHtml(v.engine)}</td>
        <td class="mono" style="color: var(--accent);">${escapeHtml(v.id)}</td>
        <td>${escapeHtml(v.language)}</td>
        <td>${escapeHtml(v.gender)}</td>
        <td style="color: var(--text-secondary);">${escapeHtml(v.description)}</td>
      </tr>`).join("") || `<tr><td colspan="5" style="color: var(--text-muted);">No voices match this filter.</td></tr>`;
  } catch (err) {
    toast(err.message, true);
  }
}

$("voice-filter-engine").addEventListener("change", loadVoices);
$("voice-filter-lang").addEventListener("input", () => {
  clearTimeout(window._vfTimer);
  window._vfTimer = setTimeout(loadVoices, 260);
});

$("btn-save-custom-http").addEventListener("click", async () => {
  try {
    const url = $("custom-url").value.trim();
    if (!url) return toast("Enter an endpoint URL.", true);
    const tpl = JSON.parse($("custom-template").value || "{}");
    const voices = $("custom-voices").value.split(",").map((s) => s.trim()).filter(Boolean);
    await fetchJson("/api/engines/custom-http", {
      method: "POST",
      body: JSON.stringify({
        url,
        body_template: tpl,
        json_audio_key: $("custom-audio-key").value.trim() || "audio",
        voices: voices.length ? voices : ["default"],
      }),
    });
    const meta = await fetchJson("/api/meta");
    state.meta = meta;
    renderEnginesGrid();
    toast("Custom HTTP TTS engine saved & enabled!");
  } catch (err) {
    toast(err.message, true);
  }
});

$("btn-save-env-key").addEventListener("click", async () => {
  try {
    const data = await fetchJson("/api/engines/configure-key", {
      method: "POST",
      body: JSON.stringify({
        env_var: $("env-key-name").value,
        value: $("env-key-value").value,
      }),
    });
    state.meta.engines = data.engines;
    renderEnginesGrid();
    $("env-key-value").value = "";
    toast("API key applied for this session.");
  } catch (err) {
    toast(err.message, true);
  }
});

/* ---------- History ---------- */
async function loadHistory() {
  try {
    const data = await fetchJson("/api/history");
    const items = data.history || [];
    $("history-list").innerHTML = items.map((h) => `
      <div class="history-row">
        <div>
          <strong style="font-size: 13.5px;">${escapeHtml(h.title)}</strong>
          <div class="mono" style="font-size: 11px; color: var(--text-muted);">${h.segments_count} lines · ${h.duration_s}s · ${h.format.toUpperCase()}</div>
        </div>
        <div style="display: flex; gap: 6px;">
          <a class="btn btn-sm" href="${h.audio_url}" download>Download ${h.format.toUpperCase()}</a>
          <a class="btn btn-sm" href="${h.srt_url}" download>SRT</a>
        </div>
      </div>`).join("") || `<p style="color: var(--text-muted);">No full narrations rendered yet. Render your first script from the Studio tab.</p>`;
  } catch (err) {
    toast(err.message, true);
  }
}

window.addEventListener("resize", () => {
  drawWaveform(state.currentJob?.waveform || [], audioEl.duration ? audioEl.currentTime / audioEl.duration : 0);
});

init();
