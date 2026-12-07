"use strict";
// Shared audio player with waveform and A/B comparison. Used by the client page and the admin page.
// A is the "main" mix (it drives the waveform and comments). B is an optional comparison source
// (another version or a reference). Both play in lockstep; switching only changes which one is audible.
window.MixPlayer = (() => {
  const fmt = (s) => { s = Math.max(0, Math.floor(s || 0)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

  // iOS ignores the volume property, so loudness matching is only offered where it works.
  const volumeWorks = (() => { const t = new Audio(); t.volume = 0.5; return t.volume === 0.5; })();

  function create(opts) {
    const el = opts.el;
    const A = new Audio(), B = new Audio();
    A.preload = B.preload = "auto";
    let main = null, compare = null, active = "A", match = false;
    let peaks = null, duration = 0, lufsA = null, lufsB = null, playing = false, destroyed = false;
    let peakTimer = null, syncTimer = null, mainToken = 0;
    const retried = { A: false, B: false };

    const canvas = el("canvas", { role: "img", "aria-label": "Waveform. Click or tap to seek." });
    const hint = el("div", { class: "hint" });
    const time = el("span", { class: "time" }, "0:00 / 0:00");
    const playBtn = el("button", { class: "play", "aria-label": "Play or pause", type: "button", onclick: () => toggle() }, "▶");
    const btnA = el("button", { class: "ab on", type: "button", onclick: () => setActive("A") }, "A");
    const btnB = el("button", { class: "ab", type: "button", disabled: true, onclick: () => setActive("B") }, "B");
    const abLabel = el("span", { class: "meta" }, "");
    const matchBox = el("input", { type: "checkbox", id: `match-${Math.random().toString(36).slice(2)}`, onchange: (e) => { match = e.target.checked; applyAudibility(); } });
    const matchRow = el("label", { class: "match", hidden: true }, matchBox, " Match loudness");
    const abRow = el("div", { class: "row abrow", hidden: true }, btnA, btnB, abLabel, matchRow);
    const root = el("div", { class: "mixplayer" },
      el("div", { class: "wave" }, canvas, hint),
      el("div", { class: "player" }, playBtn, time), abRow);

    const total = () => (isFinite(A.duration) && A.duration > 0 ? A.duration : duration) || 0;

    function palette() {
      const cs = getComputedStyle(canvas);
      const v = (n, d) => (cs.getPropertyValue(n).trim() || d);
      return { played: v("--wave-played", "#14130F"), rest: v("--wave-rest", "#CFCABB"), head: v("--wave-head", "#B5340F") };
    }

    function draw() {
      if (destroyed) return;
      const ratio = window.devicePixelRatio || 1;
      const w = Math.max(10, Math.floor(canvas.clientWidth * ratio)), h = Math.max(40, Math.floor(canvas.clientHeight * ratio));
      if (canvas.width !== w) canvas.width = w;
      if (canvas.height !== h) canvas.height = h;
      const g = canvas.getContext("2d"), col = palette();
      g.clearRect(0, 0, w, h);
      const d = total(), progress = d ? A.currentTime / d : 0, mid = h / 2 + 4 * ratio;
      const step = Math.max(2 * ratio, Math.floor(3 * ratio)); // bar pitch in device pixels, so bars stay crisp at any width
      const n = Math.max(1, Math.floor(w / step));
      if (peaks && peaks.length) {
        for (let i = 0; i < n; i++) {
          const p = peaks[Math.min(peaks.length - 1, Math.floor((i / n) * peaks.length))];
          const amp = Math.max(1.5 * ratio, p * h * 0.4);
          g.fillStyle = (i + 0.5) / n <= progress ? col.played : col.rest;
          g.fillRect(i * step, mid - amp, Math.max(1, step - ratio), amp * 2);
        }
      } else {
        g.fillStyle = col.rest; g.fillRect(0, mid - ratio, w, 2 * ratio);
        g.fillStyle = col.played; g.fillRect(0, mid - ratio, w * progress, 2 * ratio);
      }
      if (d) {
        g.fillStyle = col.head;
        for (const m of (opts.markers ? opts.markers() : [])) {
          const x = Math.min(w - 5 * ratio, Math.max(5 * ratio, (m / d) * w));
          g.beginPath(); g.arc(x, 5 * ratio, 4.5 * ratio, 0, Math.PI * 2); g.fill();
        }
        g.fillRect(Math.min(w - 2 * ratio, progress * w), 10 * ratio, 2 * ratio, h - 10 * ratio);
      }
    }

    function tick() {
      time.textContent = `${fmt(A.currentTime)} / ${fmt(total())}`;
      if (opts.onTime) opts.onTime(A.currentTime);
      draw();
    }

    function applyAudibility() {
      const aOn = active === "A" || !compare;
      A.muted = !aOn; B.muted = aOn;
      let va = 1, vb = 1;
      if (match && volumeWorks && compare && lufsA != null && lufsB != null) {
        const quiet = Math.min(lufsA, lufsB);
        va = Math.min(1, 10 ** ((quiet - lufsA) / 20));
        vb = Math.min(1, 10 ** ((quiet - lufsB) / 20));
      }
      A.volume = va; B.volume = vb;
      btnA.classList.toggle("on", aOn); btnB.classList.toggle("on", !aOn);
      btnA.setAttribute("aria-pressed", String(aOn)); btnB.setAttribute("aria-pressed", String(!aOn));
      btnA.textContent = main && main.label ? `A · ${main.label}` : "A";
      btnB.textContent = compare ? (compare.label ? `B · ${compare.label}` : "B") : "B";
      const canMatch = Boolean(compare) && volumeWorks && lufsA != null && lufsB != null;
      matchRow.hidden = !canMatch;
      if (!canMatch && match) { match = false; matchBox.checked = false; }
    }

    function setActive(which) { if (which === "B" && !compare) return; active = which; applyAudibility(); }

    async function loadInto(audio, src, which) {
      const r = await opts.fetchJson(opts.streamPath(src));
      if (destroyed) return;
      if (!r.ok) { hint.textContent = "The audio is temporarily unavailable. Please try again in a moment."; return; }
      audio.src = r.data.url;
      if (which === "A") lufsA = r.data.lufs; else lufsB = r.data.lufs;
      applyAudibility();
    }

    // Dropbox links expire after about 4 hours: fetch a fresh one once and resume where we were.
    for (const [audio, which] of [[A, "A"], [B, "B"]]) {
      audio.addEventListener("error", async () => {
        const src = which === "A" ? main : compare;
        if (!src || retried[which] || !audio.getAttribute("src")) return;
        retried[which] = true;
        const at = A.currentTime;
        await loadInto(audio, src, which);
        audio.currentTime = at;
        if (playing) audio.play().catch(() => {});
      });
    }
    A.addEventListener("timeupdate", tick);
    A.addEventListener("loadedmetadata", tick);
    A.addEventListener("ended", () => { playing = false; B.pause(); playBtn.textContent = "▶"; });

    function seek(t) {
      const d = total();
      t = Math.max(0, Math.min(d || t, t));
      A.currentTime = t;
      if (compare) B.currentTime = t;
      tick();
    }

    canvas.addEventListener("click", (e) => {
      const rect = canvas.getBoundingClientRect(), d = total();
      if (d) seek(((e.clientX - rect.left) / rect.width) * d);
    });

    function play() {
      playing = true; playBtn.textContent = "❚❚";
      A.play().catch(() => { playing = false; playBtn.textContent = "▶"; });
      if (compare) { B.currentTime = A.currentTime; B.play().catch(() => {}); }
    }
    function pause() { playing = false; playBtn.textContent = "▶"; A.pause(); B.pause(); }
    function toggle() { if (playing) pause(); else play(); }

    syncTimer = setInterval(() => {
      if (playing && compare && Math.abs(B.currentTime - A.currentTime) > 0.12) B.currentTime = A.currentTime;
    }, 250);
    window.addEventListener("resize", draw);

    async function loadPeaks(token, attempt) {
      if (!opts.peaksPath || !main || main.kind !== "version") return;
      const r = await opts.fetchJson(opts.peaksPath(main));
      if (destroyed || token !== mainToken) return;
      if (r.ok && r.data.ready) { peaks = r.data.peaks; duration = r.data.duration; hint.textContent = ""; draw(); return; }
      hint.textContent = "Preparing waveform… you can already press play.";
      if (attempt < 20) peakTimer = setTimeout(() => loadPeaks(token, attempt + 1), 8000);
    }

    async function setMain(src) {
      pause(); clearTimeout(peakTimer);
      main = src; peaks = null; duration = src.duration || 0; lufsA = null; retried.A = false;
      A.removeAttribute("src"); A.load();
      const token = ++mainToken;
      hint.textContent = "Preparing waveform…";
      draw();
      await Promise.all([loadInto(A, src, "A"), loadPeaks(token, 0)]);
    }

    async function setCompare(src) {
      pause();
      compare = src; lufsB = null; retried.B = false; active = "A";
      B.removeAttribute("src"); B.load();
      abRow.hidden = !src; btnB.disabled = !src;
      abLabel.textContent = src ? "A is your mix; B is the comparison. Switch while playing." : "";
      if (src) await loadInto(B, src, "B");
      applyAudibility();
    }

    function destroy() {
      destroyed = true; pause(); clearTimeout(peakTimer); clearInterval(syncTimer);
      window.removeEventListener("resize", draw);
      for (const a of [A, B]) { a.removeAttribute("src"); a.load(); }
    }

    return { root, setMain, setCompare, seek, destroy, redraw: draw, time: () => A.currentTime, fmt };
  }

  return { create, fmt };
})();
