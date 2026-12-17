(() => {
  "use strict";

  const T = window.__TAURI__ || {};
  const invoke = T.core?.invoke ?? (() => Promise.reject(new Error("Tauri no disponible")));
  const listen = T.event?.listen ?? (() => Promise.resolve(() => {}));
  const appWindow = T.window?.getCurrentWindow?.() ?? null;

  const $ = (id) => document.getElementById(id);
  const app = $("app");
  const root = document.documentElement;
  const barsEl = $("bars");
  const statusLabel = $("status-label");
  const headline = $("headline");
  const subline = $("subline");
  const primaryBtn = $("primary-btn");
  const primaryLabel = $("primary-label");
  const ipLabel = $("ip-label");
  const ipValue = $("ip-value");
  const portLabel = $("port-label");
  const copyBtn = $("copy-btn");
  const latencyEl = $("latency");
  const bitrateEl = $("bitrate");
  const packetsEl = $("packets");
  const remoteVolumeControl = $("remote-volume-control");
  const remoteVolumeInput = $("remote-volume");
  const remoteVolumeValue = $("remote-volume-value");
  const boostInput = $("boost");
  const boostValue = $("boost-value");
  const stepStart = $("step-start");
  const stepConnect = $("step-connect");
  const redundancyToggle = $("redundancy-toggle");
  const startupToggle = $("startup-toggle");
  const startupDesc = $("startup-desc");
  const startStreamToggle = $("start-stream-toggle");
  const allowedIpToggle = $("allowed-ip-toggle");
  const allowedIpInput = $("allowed-ip-input");
  const allowedIpRow = $("allowed-ip-row");
  const settingsColor = $("settings-color");
  const colorBtn = $("color-btn");
  const toastEl = $("toast");

  const ACCENT_KEY = "audioh.accent";
  const REDUNDANCY_KEY = "audioh.redundancy";
  const APPEARANCE_KEY = "audioh.appearance";
  const LEGACY_BACKGROUND_KEY = "audioh.background";

  const DEFAULT_ACCENT = "#FF3048";
  const ACCENT_PRESETS = [
    "#FF3048", "#F5B301", "#9146FF", "#43B581",
    "#FF4F9D", "#3B82F6", "#A0522D", "#E7E9F0"
  ];

  const PROFILES = {
    original: {
      label: "Original", hint: "Grises neutros, el aspecto de siempre.",
      dark: ["#08090D", "#10131B", "#161A24", "#242A38"],
      light: ["#F5F6FA", "#FFFFFF", "#EDF0F6", "#D7DCE8"]
    },
    midnight: {
      label: "Midnight", hint: "Fondos casi negros, sin color añadido.",
      dark: ["#05060A", "#0B0D13", "#11141C", "#1B1F2A"],
      light: ["#F1F2F6", "#FBFBFD", "#E8EAF1", "#D2D6E0"]
    },
    amethyst: {
      label: "Amethyst", hint: "Grises inclinados hacia el morado.",
      dark: ["#0B0712", "#140E1E", "#1B1428", "#2D2340"],
      light: ["#F7F4FB", "#FFFFFF", "#EEE8F7", "#DCCFE9"]
    },
    rosewood: {
      label: "Rosewood", hint: "Un rosa oscuro, cálido y apagado.",
      dark: ["#12080C", "#1B0E14", "#23131C", "#3A2230"],
      light: ["#FBF4F7", "#FFFFFF", "#F5E9EF", "#E8D1DB"]
    },
    ember: {
      label: "Ember", hint: "Naranja quemado sobre grises profundos.",
      dark: ["#120B07", "#1B110B", "#24170F", "#3B2A1C"],
      light: ["#FBF6F2", "#FFFFFF", "#F3EAE3", "#E5D5C8"]
    },
    forest: {
      label: "Forest", hint: "Verde bosque, sobrio y natural.",
      dark: ["#07110C", "#0C1812", "#11211A", "#1D3428"],
      light: ["#F3F8F5", "#FFFFFF", "#E8F1EC", "#CFE0D6"]
    },
    abyss: {
      label: "Abyss", hint: "Azul profundo, como una noche clara.",
      dark: ["#071019", "#0B1824", "#10202F", "#1C344A"],
      light: ["#F2F6FA", "#FFFFFF", "#E6EDF4", "#CEDAE6"]
    },
    amber: {
      label: "Amber", hint: "Amarillo cálido, sin perder el contraste.",
      dark: ["#110E07", "#1A1509", "#231D0F", "#3A311C"],
      light: ["#FAF8F0", "#FFFFFF", "#F1ECDD", "#E2D8C0"]
    },
    creeper: {
      label: "Creeper", hint: "Verde ácido con superficies muy oscuras.",
      dark: ["#0A1206", "#111B0B", "#17260F", "#2A4020"],
      light: ["#F4F9F0", "#FFFFFF", "#E9F2E3", "#D2E2C8"]
    }
  };

  const DEFAULT_APPEARANCE = {
    theme: "dark",
    profile: "original",
    accent: DEFAULT_ACCENT,
    brightness: 100,
    fontScale: 120,
    corners: "compact",
    animations: true
  };

  let serverOn = false;
  let connected = false;
  let clientIp = "";
  let remoteVolume = null;
  let remoteVolumeChangedAt = 0;
  let boostDb = 0;
  let localIp = "Detectando…";
  let port = 12345;
  let level = 0;
  let shownLevel = 0;
  let busy = false;
  let noticeUntil = 0;
  let toastTimer = 0;
  let settingsTab = "general";

  let appearance = loadAppearance();
  // 1.6.0 removed custom background images; drop legacy data on boot.
  try {
    localStorage.removeItem(LEGACY_BACKGROUND_KEY);
    localStorage.setItem(APPEARANCE_KEY, JSON.stringify(appearance));
  } catch (_) {}
  let committedAccent = appearance.accent;

  // ---- colour helpers -------------------------------------------------
  function normalizeHex(value) {
    const match = String(value).trim().match(/^#?([0-9a-f]{6})$/i);
    return match ? `#${match[1].toUpperCase()}` : DEFAULT_ACCENT;
  }

  function hexToRgb(hex) {
    const value = normalizeHex(hex).slice(1);
    return [parseInt(value.slice(0, 2), 16), parseInt(value.slice(2, 4), 16), parseInt(value.slice(4, 6), 16)];
  }

  function rgbToHex(r, g, b) {
    return `#${[r, g, b].map((v) => Math.round(v).toString(16).padStart(2, "0")).join("").toUpperCase()}`;
  }

  function rgbString(hex) {
    const [r, g, b] = hexToRgb(hex);
    return `${r}, ${g}, ${b}`;
  }

  function rgba(hex, alpha) {
    return `rgba(${rgbString(hex)}, ${alpha})`;
  }

  function rgbToHsv(r, g, b) {
    r /= 255; g /= 255; b /= 255;
    const max = Math.max(r, g, b), min = Math.min(r, g, b);
    const delta = max - min;
    let h = 0;
    if (delta !== 0) {
      if (max === r) h = ((g - b) / delta) % 6;
      else if (max === g) h = (b - r) / delta + 2;
      else h = (r - g) / delta + 4;
      h /= 6;
      if (h < 0) h += 1;
    }
    return [h, max === 0 ? 0 : delta / max, max];
  }

  function hsvToRgb(h, s, v) {
    h = ((h % 1) + 1) % 1;
    const sector = Math.floor(h * 6);
    const fraction = h * 6 - sector;
    const p = v * (1 - s);
    const q = v * (1 - s * fraction);
    const t = v * (1 - s * (1 - fraction));
    const [r, g, b] = [
      [v, t, p], [q, v, p], [p, v, t], [p, q, v], [t, p, v], [v, p, q]
    ][sector % 6];
    return [r * 255, g * 255, b * 255];
  }

  function hsvToHex(h, s, v) {
    const [r, g, b] = hsvToRgb(h, s, v);
    return rgbToHex(r, g, b);
  }

  function adjustSurface(hex, brightness) {
    if (brightness === 100) return normalizeHex(hex);
    const amount = Math.min(0.18, (Math.abs(brightness - 100) / 100) * 0.45);
    const target = brightness > 100 ? 255 : 0;
    const [r, g, b] = hexToRgb(hex);
    const mix = (value) => Math.round(value + (target - value) * amount);
    return rgbToHex(mix(r), mix(g), mix(b));
  }

  function luminance(hex) {
    const [r, g, b] = hexToRgb(hex);
    return (0.299 * r + 0.587 * g + 0.114 * b) / 255;
  }

  // ---- appearance persistence -----------------------------------------
  function loadAppearance() {
    let saved = null;
    let storedAccent = null;
    try {
      saved = JSON.parse(localStorage.getItem(APPEARANCE_KEY) || "null");
      storedAccent = localStorage.getItem(ACCENT_KEY);
    } catch (_) {
      // Corrupt or unavailable storage: defaults.
    }
    const value = saved && typeof saved === "object" ? saved : {};
    const merged = { ...DEFAULT_APPEARANCE, ...value };
    // Persist only the current fields: legacy background/glass keys are dropped.
    return {
      theme: ["dark", "light", "auto"].includes(merged.theme) ? merged.theme : DEFAULT_APPEARANCE.theme,
      profile: PROFILES[merged.profile] ? merged.profile : DEFAULT_APPEARANCE.profile,
      accent: normalizeHex(value.accent || storedAccent || DEFAULT_ACCENT),
      brightness: Number.isFinite(Number(merged.brightness))
        ? Math.min(140, Math.max(60, Number(merged.brightness)))
        : DEFAULT_APPEARANCE.brightness,
      fontScale: Number.isFinite(Number(merged.fontScale))
        ? Math.min(140, Math.max(90, Number(merged.fontScale)))
        : DEFAULT_APPEARANCE.fontScale,
      corners: ["compact", "soft", "round"].includes(merged.corners)
        ? merged.corners
        : DEFAULT_APPEARANCE.corners,
      animations: merged.animations !== false
    };
  }

  function saveAppearance() {
    try {
      localStorage.setItem(APPEARANCE_KEY, JSON.stringify(appearance));
      localStorage.setItem(ACCENT_KEY, appearance.accent);
    } catch (_) {
      // Appearance still works for this session.
    }
  }

  function patchAppearance(patch) {
    appearance = { ...appearance, ...patch };
    saveAppearance();
    applyAppearance();
  }

  // ---- appearance application -----------------------------------------
  function resolvedDark() {
    if (appearance.theme === "dark") return true;
    if (appearance.theme === "light") return false;
    return window.matchMedia("(prefers-color-scheme: dark)").matches;
  }

  function applyAppearance() {
    const dark = resolvedDark();
    const profile = PROFILES[appearance.profile] || PROFILES.original;
    const base = dark ? profile.dark : profile.light;
    const [bg, panel, panel2, border] = base.map((value) => adjustSurface(value, appearance.brightness));
    const text = dark ? "#F5F6FA" : "#11131A";
    const muted = dark ? "#9AA0AC" : "#5C6270";
    const muted2 = dark ? "#686E7B" : "#8A8F9B";
    const radius = { compact: 12, soft: 18, round: 24 }[appearance.corners] || 12;
    const accent = normalizeHex(appearance.accent);

    root.dataset.theme = dark ? "dark" : "light";
    root.dataset.profile = appearance.profile;
    root.dataset.motion = appearance.animations ? "on" : "off";

    const vars = {
      "--accent": accent,
      "--accent-rgb": rgbString(accent),
      "--on-accent": luminance(accent) > 0.58 ? "#111318" : "#FFFFFF",
      "--bg": bg,
      "--bg-rgb": rgbString(bg),
      "--panel": panel,
      "--panel-rgb": rgbString(panel),
      "--panel-2": panel2,
      "--panel-2-rgb": rgbString(panel2),
      "--panel-3": adjustSurface(panel2, appearance.brightness - 6),
      "--line": rgba(border, 0.58),
      "--line-strong": rgba(border, 0.90),
      "--text": text,
      "--muted": muted,
      "--muted-2": muted2,
      "--sheen": dark ? "rgba(255, 255, 255, 0.045)" : "rgba(0, 0, 0, 0.032)",
      "--sheen-strong": dark ? "rgba(255, 255, 255, 0.10)" : "rgba(0, 0, 0, 0.065)",
      "--shadow": dark ? "0 20px 50px rgba(0, 0, 0, 0.35)" : "0 18px 42px rgba(40, 48, 68, 0.14)",
      "--radius": `${Math.max(10, radius - 2)}px`,
      "--radius-sm": `${Math.max(7, radius - 4)}px`,
      "--radius-lg": `${radius + 4}px`,
      "--fs-scale": String(appearance.fontScale / 100)
    };
    for (const [key, value] of Object.entries(vars)) {
      root.style.setProperty(key, value);
    }

    const themeMeta = document.querySelector('meta[name="theme-color"]');
    if (themeMeta) themeMeta.setAttribute("content", bg);

    if (settingsColor) settingsColor.style.background = "";
    for (const el of document.querySelectorAll(".accent-dot")) el.style.background = accent;
    const preview = $("color-preview");
    if (preview) preview.style.background = accent;
    committedAccent = accent;

    syncAppearanceControls();
    syncAnimationState();
  }

  function syncAppearanceControls() {
    for (const button of document.querySelectorAll("[data-theme-value]")) {
      button.classList.toggle("active", button.dataset.themeValue === appearance.theme);
    }
    for (const button of document.querySelectorAll("[data-profile-value]")) {
      button.classList.toggle("active", button.dataset.profileValue === appearance.profile);
    }
    for (const button of document.querySelectorAll("[data-corner-value]")) {
      button.classList.toggle("active", button.dataset.cornerValue === appearance.corners);
    }
    for (const button of document.querySelectorAll(".accent-swatch")) {
      button.classList.toggle("active", normalizeHex(button.dataset.accent) === normalizeHex(appearance.accent));
    }

    const activeProfile = PROFILES[appearance.profile] || PROFILES.original;
    const hint = $("profile-hint");
    if (hint) hint.textContent = activeProfile.hint;
    const profileCurrent = $("profile-current");
    if (profileCurrent) profileCurrent.textContent = activeProfile.label;

    const values = {
      "ui-brightness": appearance.brightness,
      "ui-font-size": appearance.fontScale
    };
    for (const [id, value] of Object.entries(values)) {
      const input = $(id);
      if (input && document.activeElement !== input) input.value = String(value);
    }
    const labels = {
      "ui-brightness-value": `${appearance.brightness}%`,
      "ui-font-size-value": `${appearance.fontScale}%`
    };
    for (const [id, value] of Object.entries(labels)) {
      const el = $(id);
      if (el) el.textContent = value;
    }
    const animationsToggle = $("animations-toggle");
    if (animationsToggle) renderSwitch(animationsToggle, appearance.animations);
    updateProfilePreviews();
  }

  function profilePreviewColors(profile, dark) {
    // Real palette colors of this profile. Pairing its deepest border with the
    // tinted light border/surface keeps the hue readable over both themes.
    return dark
      ? [profile.dark[3], profile.light[3], profile.light[2]]
      : [profile.light[3], profile.dark[3], profile.light[2]];
  }

  function updateProfilePreviews() {
    const dark = resolvedDark();
    for (const button of document.querySelectorAll("[data-profile-value]")) {
      const profile = PROFILES[button.dataset.profileValue];
      const dots = button.querySelectorAll(".profile-dots i");
      if (!profile || dots.length < 3) continue;
      const colors = profilePreviewColors(profile, dark);
      dots.forEach((dot, index) => {
        dot.style.background = colors[index];
      });
    }
  }

  function buildAppearanceControls() {
    const profileAccordion = $("profile-accordion");
    const profileToggle = $("profile-toggle");
    const profilePanel = $("profile-panel");

    function setProfileOpen(open) {
      if (!profileAccordion || !profileToggle) return;
      profileAccordion.classList.toggle("open", open);
      profileToggle.setAttribute("aria-expanded", String(open));
      if (profilePanel) profilePanel.setAttribute("aria-hidden", String(!open));
    }

    profileToggle?.addEventListener("click", () => {
      setProfileOpen(!profileAccordion.classList.contains("open"));
    });
    setProfileOpen(false);

    const profileGrid = $("profile-grid");
    if (profileGrid) {
      profileGrid.innerHTML = Object.entries(PROFILES).map(([key, profile]) => `
        <button type="button" class="profile-option" data-profile-value="${key}" title="${profile.hint}">
          <span class="profile-dots" aria-hidden="true"><i></i><i></i><i></i></span>
          <span class="profile-name">${profile.label}</span>
        </button>
      `).join("");
      profileGrid.addEventListener("click", (event) => {
        const button = event.target.closest("[data-profile-value]");
        if (button) patchAppearance({ profile: button.dataset.profileValue });
      });
    }

    const presets = $("accent-presets");
    if (presets) {
      presets.innerHTML = ACCENT_PRESETS.map((color) => `
        <button type="button" class="accent-swatch" data-accent="${color}"
                style="background:${color}" aria-label="Acento ${color}"></button>
      `).join("");
      presets.addEventListener("click", (event) => {
        const button = event.target.closest("[data-accent]");
        if (button) {
          patchAppearance({ accent: normalizeHex(button.dataset.accent) });
          toast("Color de acento actualizado");
        }
      });
    }

    const themeSeg = $("theme-seg");
    if (themeSeg) {
      themeSeg.addEventListener("click", (event) => {
        const button = event.target.closest("[data-theme-value]");
        if (button) patchAppearance({ theme: button.dataset.themeValue });
      });
    }

    const cornerSeg = $("corner-seg");
    if (cornerSeg) {
      cornerSeg.addEventListener("click", (event) => {
        const button = event.target.closest("[data-corner-value]");
        if (button) patchAppearance({ corners: button.dataset.cornerValue });
      });
    }
  }

  function bindAppearanceInputs() {
    const bindRange = (id, key, outputId, format) => {
      const input = $(id);
      if (!input) return;
      input.addEventListener("input", () => {
        const value = Number(input.value);
        appearance = { ...appearance, [key]: value };
        const output = $(outputId);
        if (output) output.textContent = format(value);
        applyAppearance();
        scheduleSave();
      });
    };
    bindRange("ui-brightness", "brightness", "ui-brightness-value", (v) => `${v}%`);
    bindRange("ui-font-size", "fontScale", "ui-font-size-value", (v) => `${v}%`);

    $("animations-toggle")?.addEventListener("click", () => {
      patchAppearance({ animations: !appearance.animations });
    });

    $("appearance-reset")?.addEventListener("click", () => {
      appearance = { ...DEFAULT_APPEARANCE };
      saveAppearance();
      applyAppearance();
      toast("Apariencia restablecida");
    });
  }

  function bindAbout() {
    const setOpen = (container, button, open) => {
      container.classList.toggle("open", open);
      button.setAttribute("aria-expanded", String(open));
    };
    document.querySelectorAll("[data-about-toggle]").forEach((button) => {
      const panel = button.closest(".about-panel");
      if (!panel) return;
      button.addEventListener("click", () => {
        setOpen(panel, button, !panel.classList.contains("open"));
      });
    });
    document.querySelectorAll("[data-term-toggle]").forEach((button) => {
      const term = button.closest(".about-term");
      if (!term) return;
      button.addEventListener("click", () => {
        setOpen(term, button, !term.classList.contains("open"));
      });
    });
    document.querySelectorAll("[data-external-url]").forEach((button) => {
      button.addEventListener("click", () => {
        invoke("open_external", { url: button.dataset.externalUrl }).catch(() => {
          toast("No se pudo abrir el enlace", true);
        });
      });
    });
  }

  let saveTimer = 0;
  function scheduleSave() {
    clearTimeout(saveTimer);
    saveTimer = setTimeout(saveAppearance, 160);
  }

  // ---- toast ----------------------------------------------------------
  function toast(message, error = false) {
    clearTimeout(toastTimer);
    toastEl.textContent = message;
    toastEl.classList.toggle("error", error);
    toastEl.classList.add("show");
    toastTimer = setTimeout(() => toastEl.classList.remove("show"), 3600);
  }

  async function call(command, args) {
    try {
      return await invoke(command, args || {});
    } catch (error) {
      console.error(command, error);
      toast("No se pudo completar la acción", true);
      return null;
    }
  }

  // ---- interface state ------------------------------------------------
  function currentIpText() {
    if (connected && clientIp) return clientIp;
    return localIp === "Sin red" ? "Sin red local" : `${localIp}:${port}`;
  }

  function renderAudioControls() {
    const ready = connected && remoteVolume !== null;
    remoteVolumeInput.disabled = !ready;
    remoteVolumeControl.classList.toggle("off", !ready);
    remoteVolumeValue.textContent = ready ? `${remoteVolume}%` : "—";
    if (ready) {
      remoteVolumeInput.value = String(remoteVolume);
    }
    boostValue.textContent = boostDb > 0 ? `+${boostDb} dB` : "0 dB";
    if (document.activeElement !== boostInput) {
      boostInput.value = String(boostDb);
    }
  }

  function applyRemoteVolume(percent) {
    if (percent === null || percent === undefined) {
      remoteVolume = null;
      renderAudioControls();
      return;
    }
    const next = Math.max(0, Math.min(100, Math.round(Number(percent))));
    // Ignore the phone's echo while the slider is moving. After a short pause,
    // accept external changes such as the hardware volume buttons.
    if (!connected || Date.now() - remoteVolumeChangedAt > 500) {
      remoteVolume = next;
    }
    renderAudioControls();
  }

  function applyBoost(value) {
    const numeric = Number(value);
    boostDb = Number.isFinite(numeric)
      ? Math.max(0, Math.min(12, Math.round(numeric)))
      : 0;
    boostInput.value = String(boostDb);
    renderAudioControls();
  }

  function renderState() {
    const notice = Date.now() < noticeUntil;
    const state = notice ? "notice" : connected ? "live" : serverOn ? "listening" : "idle";
    app.dataset.state = state;

    statusLabel.textContent = notice ? "ATENCIÓN" : connected ? "EN VIVO" : serverOn ? "ESCUCHANDO" : "LISTO";
    headline.textContent = connected
      ? "Transmitiendo audio"
      : serverOn
        ? "Esperando al teléfono"
        : "Listo para transmitir";
    subline.textContent = connected
      ? "Conexión cifrada AES-256-GCM · audio Opus"
      : serverOn
        ? "Abre AudioH en Android y pulsa Conectar."
        : "Tu PC y tu teléfono, en la misma red.";

    primaryLabel.textContent = serverOn ? "Detener transmisión" : "Iniciar transmisión";
    ipLabel.textContent = connected ? "CONECTADO A" : "TU IP";
    ipValue.textContent = currentIpText();
    portLabel.textContent = String(port);
    copyBtn.disabled = localIp === "Sin red" && !connected;
    copyBtn.style.opacity = copyBtn.disabled ? "0.35" : "";

    stepStart.classList.toggle("done", serverOn);
    stepConnect.classList.toggle("done", connected);

    if (!serverOn) {
      latencyEl.textContent = "—";
      bitrateEl.textContent = "—";
      packetsEl.textContent = "0";
      level = 0;
    } else if (!connected) {
      latencyEl.textContent = "—";
      bitrateEl.textContent = "—";
    }
    document.title = connected ? "AudioH · En vivo" : "AudioH";
    renderAudioControls();
    syncAnimationState();
  }

  function setServerState(nextServer, nextConnected, ip) {
    serverOn = Boolean(nextServer);
    connected = Boolean(nextConnected);
    if (ip) clientIp = ip;
    if (!connected) {
      clientIp = "";
      remoteVolume = null;
    }
    renderState();
  }

  // ---- waveform -------------------------------------------------------
  const BAR_COUNT = 40;
  const barEls = [];
  for (let i = 0; i < BAR_COUNT; i++) {
    const bar = document.createElement("span");
    bar.className = "bar";
    barsEl.appendChild(bar);
    barEls.push(bar);
  }

  const spectrumTarget = new Float32Array(BAR_COUNT);
  const spectrumShown = new Float32Array(BAR_COUNT);
  let lastSpectrumAt = 0;
  let rafId = 0;
  let lastAnimAt = 0;

  function animate(now) {
    if (now - lastAnimAt < 19) {
      rafId = requestAnimationFrame(animate);
      return;
    }
    lastAnimAt = now;
    const t = now / 1000;
    shownLevel += (level - shownLevel) * 0.13;
    const useSpectrum = connected && now - lastSpectrumAt < 280;

    for (let i = 0; i < barEls.length; i++) {
      const phase = i / barEls.length;
      const wave = (Math.sin(t * 2.6 + phase * 9.2) * 0.5 + 0.5)
        * (0.62 + 0.38 * (Math.cos(t * 1.1 + phase * 4.0) * 0.5 + 0.5));
      let value;

      if (useSpectrum) {
        const target = spectrumTarget[i];
        const shown = spectrumShown[i];
        spectrumShown[i] = target > shown ? target : shown + (target - shown) * 0.55;
        value = 0.055 + spectrumShown[i] * 0.945;
      } else {
        spectrumShown[i] *= 0.9;
        if (connected) value = 0.22 + shownLevel * 1.08 + wave * 0.3;
        else if (serverOn) value = 0.24 + wave * 0.4;
        else value = 0.14 + wave * 0.22;
      }

      barEls[i].style.height = `${Math.max(4, Math.min(1, value) * 100)}%`;
    }

    rafId = requestAnimationFrame(animate);
  }

  function startAnimation() {
    if (!rafId) {
      lastAnimAt = 0;
      rafId = requestAnimationFrame(animate);
    }
  }

  function stopAnimation() {
    if (rafId) cancelAnimationFrame(rafId);
    rafId = 0;
  }

  function syncAnimationState() {
    if (document.hidden) {
      stopAnimation();
      return;
    }
    const notice = Date.now() < noticeUntil;
    if (serverOn && !connected && !notice) {
      stopAnimation();
      return;
    }
    startAnimation();
  }

  function setWindowHidden(hidden) {
    document.body.classList.toggle("window-hidden", hidden);
    if (hidden) stopAnimation();
    else syncAnimationState();
  }

  document.addEventListener("visibilitychange", () => setWindowHidden(document.hidden));

  if (!document.hidden) startAnimation();

  // ---- controls -------------------------------------------------------
  primaryBtn.addEventListener("click", async () => {
    if (busy) return;
    busy = true;
    primaryBtn.classList.add("busy");
    await call("toggle_server");
    setTimeout(() => {
      busy = false;
      primaryBtn.classList.remove("busy");
    }, 550);
  });

  copyBtn.addEventListener("click", async () => {
    if (copyBtn.disabled) return;
    const ok = await call("copy_text", { text: currentIpText() });
    if (ok) toast("Dirección copiada");
    else toast("No se pudo copiar la dirección", true);
  });

  $("minimize-btn").addEventListener("click", () => call("window_minimize"));
  $("close-btn").addEventListener("click", () => call("window_close"));

  $("titlebar").addEventListener("mousedown", (event) => {
    if (event.button !== 0 || event.target.closest("button")) return;
    if (appWindow?.startDragging) appWindow.startDragging();
  });

  // ---- modals and tabs ------------------------------------------------
  const overlays = [$("settings-modal"), $("color-modal")];
  let previousFocus = null;

  function showSettingsTab(tab) {
    settingsTab = tab;
    for (const button of document.querySelectorAll("[data-settings-tab]")) {
      const active = button.dataset.settingsTab === tab;
      button.classList.toggle("active", active);
      button.setAttribute("aria-selected", String(active));
    }
    for (const panel of document.querySelectorAll("[data-settings-panel]")) {
      const active = panel.dataset.settingsPanel === tab;
      panel.classList.toggle("active", active);
      panel.hidden = !active;
    }
    const body = $("settings-body");
    if (body) body.scrollTop = 0;
  }

  document.querySelectorAll("[data-settings-tab]").forEach((button) => {
    button.addEventListener("click", () => showSettingsTab(button.dataset.settingsTab));
  });

  function openModal(id) {
    const modal = $(id);
    if (!modal) return;
    previousFocus = document.activeElement;
    modal.classList.add("open");
    modal.setAttribute("aria-hidden", "false");
    setTimeout(() => {
      const preferred = id === "settings-modal" ? modal.querySelector(".settings-tab.active") : null;
      const target = preferred || modal.querySelector("button, input, [tabindex]");
      if (target) target.focus();
    }, 40);
  }

  function closeModal(id) {
    const modal = $(id);
    if (!modal) return;
    modal.classList.remove("open");
    modal.setAttribute("aria-hidden", "true");
    if (previousFocus && typeof previousFocus.focus === "function") {
      previousFocus.focus();
      previousFocus = null;
    }
  }

  for (const modal of overlays) {
    modal.addEventListener("mousedown", (event) => {
      if (event.target === modal) closeModal(modal.id);
    });
  }

  document.querySelectorAll("[data-close]").forEach((button) => {
    button.addEventListener("click", () => closeModal(button.dataset.close));
  });

  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape") {
      for (const modal of overlays) {
        if (modal.classList.contains("open")) closeModal(modal.id);
      }
    }
  });

  $("settings-btn").addEventListener("click", () => {
    showSettingsTab(settingsTab);
    openModal("settings-modal");
  });

  function renderSwitch(button, on) {
    if (!button) return;
    button.classList.toggle("on", on);
    button.setAttribute("aria-checked", String(on));
  }

  // ---- general settings ----------------------------------------------
  let redundancy = false;
  try { redundancy = localStorage.getItem(REDUNDANCY_KEY) === "1"; } catch (_) {}
  renderSwitch(redundancyToggle, redundancy);
  redundancyToggle.addEventListener("click", () => {
    redundancy = !redundancy;
    renderSwitch(redundancyToggle, redundancy);
    try { localStorage.setItem(REDUNDANCY_KEY, redundancy ? "1" : "0"); } catch (_) {}
    call("set_redundancy", { enabled: redundancy });
  });

  let startStreamOnLaunch = false;

  function applyStartStream(value) {
    startStreamOnLaunch = Boolean(value);
    renderSwitch(startStreamToggle, startStreamOnLaunch);
  }

  startStreamToggle.addEventListener("click", async () => {
    const desired = !startStreamOnLaunch;
    const ok = await call("set_start_stream_on_launch", { enabled: desired });
    if (ok) {
      applyStartStream(desired);
      toast(desired ? "Se iniciará al abrir AudioH" : "Inicio automático desactivado");
    } else {
      applyStartStream(!desired);
      toast("No se pudo guardar la opción", true);
    }
  });

  let allowedIp = "";

  function applyAllowedIp(value) {
    allowedIp = String(value || "").trim();
    renderSwitch(allowedIpToggle, Boolean(allowedIp));
    allowedIpInput.value = allowedIp;
    allowedIpRow.classList.toggle("off", !allowedIp);
  }

  async function saveAllowedIp(value) {
    const ok = await call("set_allowed_ip", { ip: value });
    if (ok) {
      applyAllowedIp(value);
      toast(value ? `Solo se aceptará ${value}` : "Cualquier IP de la red puede conectar");
    } else {
      toast("Escribe una IPv4 válida de tu red local, por ejemplo 192.168.1.50", true);
      applyAllowedIp(allowedIp);
    }
    return ok;
  }

  allowedIpToggle.addEventListener("click", async () => {
    if (allowedIp) {
      await saveAllowedIp("");
    } else {
      const value = allowedIpInput.value.trim();
      if (!value) {
        allowedIpInput.focus();
        toast("Escribe la IP de tu teléfono para activar el filtro", true);
        return;
      }
      await saveAllowedIp(value);
    }
  });

  allowedIpInput.addEventListener("keydown", async (event) => {
    if (event.key === "Enter") {
      event.preventDefault();
      allowedIpInput.blur();
      if (allowedIpInput.value.trim()) await saveAllowedIp(allowedIpInput.value.trim());
    }
  });

  allowedIpInput.addEventListener("change", async () => {
    if (!allowedIp) return;
    await saveAllowedIp(allowedIpInput.value.trim());
  });

  let startup = false;
  let startupSupported = true;

  function applyStartup(value, supported) {
    startup = Boolean(value);
    startupSupported = Boolean(supported);
    renderSwitch(startupToggle, startup);
    startupToggle.disabled = !startupSupported;
    startupDesc.textContent = startupSupported
      ? "Inicia AudioH con el sistema"
      : "No disponible en este sistema";
  }

  startupToggle.addEventListener("click", async () => {
    if (!startupSupported) return;
    const desired = !startup;
    const ok = await call("set_startup", { enabled: desired });
    if (ok) {
      applyStartup(desired, true);
    } else {
      applyStartup(!desired, true);
      toast("No se pudo cambiar el inicio automático", true);
    }
  });

  // ---- live audio controls -------------------------------------------
  let remoteVolumeTimer = 0;
  let pendingRemoteVolume = null;

  function queueRemoteVolume(percent) {
    pendingRemoteVolume = percent;
    if (remoteVolumeTimer) return;
    remoteVolumeTimer = setTimeout(() => {
      remoteVolumeTimer = 0;
      const value = pendingRemoteVolume;
      pendingRemoteVolume = null;
      if (value !== null) call("set_remote_volume", { percent: value });
    }, 50);
  }

  remoteVolumeInput.addEventListener("input", () => {
    const percent = Number(remoteVolumeInput.value);
    remoteVolume = percent;
    remoteVolumeChangedAt = Date.now();
    renderAudioControls();
    queueRemoteVolume(percent);
  });

  let boostTimer = 0;
  let pendingBoost = null;

  function queueBoost(db) {
    pendingBoost = db;
    if (boostTimer) return;
    boostTimer = setTimeout(() => {
      boostTimer = 0;
      const value = pendingBoost;
      pendingBoost = null;
      if (value !== null) {
        call("set_boost", { db: value }).then((saved) => {
          if (saved === false) toast("No se pudo guardar el refuerzo", true);
        });
      }
    }, 120);
  }

  boostInput.addEventListener("input", () => {
    boostDb = Number(boostInput.value);
    renderAudioControls();
    queueBoost(boostDb);
  });

  // ---- colour picker --------------------------------------------------
  let previewHsv = rgbToHsv(...hexToRgb(appearance.accent));
  let draggingSv = false;
  let draggingHue = false;

  const svArea = $("sv-area");
  const svCursor = $("sv-cursor");
  const hueArea = $("hue-area");
  const hueCursor = $("hue-cursor");
  const colorPreview = $("color-preview");
  const colorHex = $("color-hex");

  function renderColor() {
    const [h, s, v] = previewHsv;
    const hueHex = hsvToHex(h, 1, 1);
    svArea.style.setProperty("--hue-color", hueHex);
    svCursor.style.left = `${s * 100}%`;
    svCursor.style.top = `${(1 - v) * 100}%`;
    hueCursor.style.left = `${h * 100}%`;
    const hex = hsvToHex(h, s, v);
    colorPreview.style.background = hex;
    colorHex.textContent = hex;
  }

  function updateSv(event) {
    const rect = svArea.getBoundingClientRect();
    const s = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width));
    const v = Math.max(0, Math.min(1, 1 - (event.clientY - rect.top) / rect.height));
    previewHsv[1] = s;
    previewHsv[2] = v;
    renderColor();
  }

  function updateHue(event) {
    const rect = hueArea.getBoundingClientRect();
    previewHsv[0] = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width));
    renderColor();
  }

  svArea.addEventListener("pointerdown", (event) => {
    draggingSv = true;
    svArea.setPointerCapture(event.pointerId);
    updateSv(event);
  });
  svArea.addEventListener("pointermove", (event) => {
    if (draggingSv) updateSv(event);
  });
  svArea.addEventListener("pointerup", (event) => {
    draggingSv = false;
    svArea.releasePointerCapture?.(event.pointerId);
  });
  svArea.addEventListener("pointercancel", () => { draggingSv = false; });

  hueArea.addEventListener("pointerdown", (event) => {
    draggingHue = true;
    hueArea.setPointerCapture(event.pointerId);
    updateHue(event);
  });
  hueArea.addEventListener("pointermove", (event) => {
    if (draggingHue) updateHue(event);
  });
  hueArea.addEventListener("pointerup", (event) => {
    draggingHue = false;
    hueArea.releasePointerCapture?.(event.pointerId);
  });
  hueArea.addEventListener("pointercancel", () => { draggingHue = false; });

  function openColor() {
    closeModal("settings-modal");
    previewHsv = rgbToHsv(...hexToRgb(committedAccent));
    renderColor();
    openModal("color-modal");
  }

  colorBtn.addEventListener("click", openColor);
  settingsColor.addEventListener("click", openColor);

  $("color-cancel").addEventListener("click", () => closeModal("color-modal"));

  $("color-apply").addEventListener("click", () => {
    const accent = hsvToHex(...previewHsv);
    appearance = { ...appearance, accent };
    saveAppearance();
    applyAppearance();
    closeModal("color-modal");
    toast("Color actualizado");
  });

  // ---- Tauri events ---------------------------------------------------
  listen("audio-state", (event) => {
    const payload = event.payload || {};
    setServerState(payload.server_on, payload.connected, payload.client_ip);
  }).catch(console.error);

  listen("audio-stats", (event) => {
    const payload = event.payload || {};
    const latency = Number(payload.latency_ms || 0);
    const bitrate = Number(payload.bitrate_kbps || 0);
    level = Math.max(0, Math.min(1, Number(payload.level || 0)));
    latencyEl.textContent = connected ? latency.toFixed(1) : "—";
    bitrateEl.textContent = connected && bitrate > 0 ? String(bitrate) : "—";
    packetsEl.textContent = Number(payload.packets || 0).toLocaleString("es-ES");
  }).catch(console.error);

  listen("audio-volume", (event) => {
    const payload = event.payload || {};
    applyRemoteVolume(payload.percent);
  }).catch(console.error);

  listen("audio-spectrum", (event) => {
    const payload = event.payload || {};
    const bands = Array.isArray(payload.bands) ? payload.bands : null;
    if (!bands || bands.length === 0) return;
    level = Math.max(0, Math.min(1, Number(payload.level || 0)));
    for (let i = 0; i < BAR_COUNT; i++) {
      const position = (i / (BAR_COUNT - 1)) * (bands.length - 1);
      const low = Math.floor(position);
      const high = Math.min(bands.length - 1, low + 1);
      const fraction = position - low;
      const a = Math.max(0, Math.min(1, Number(bands[low] || 0)));
      const b = Math.max(0, Math.min(1, Number(bands[high] || 0)));
      spectrumTarget[i] = a + (b - a) * fraction;
    }
    lastSpectrumAt = performance.now();
  }).catch(console.error);

  listen("audio-notice", (event) => {
    const message = typeof event.payload === "string" ? event.payload : "Ha ocurrido un problema";
    noticeUntil = Date.now() + 6200;
    renderState();
    toast(message, true);
    setTimeout(renderState, 6300);
  }).catch(console.error);

  listen("ui-hidden", () => setWindowHidden(true)).catch(console.error);
  listen("ui-shown", () => setWindowHidden(false)).catch(console.error);

  // ---- boot -----------------------------------------------------------
  async function boot() {
    buildAppearanceControls();
    bindAppearanceInputs();
    bindAbout();
    applyAppearance();
    renderState();

    const initial = await call("get_initial");
    if (initial) {
      localIp = initial.local_ip || "Sin red";
      port = Number(initial.port || 12345);
      serverOn = Boolean(initial.server_on);
      applyAllowedIp(initial.allowed_ip || "");
      applyStartStream(initial.start_stream_on_launch);
      applyBoost(initial.boost_db);
      applyStartup(initial.startup, initial.startup_supported);
      call("set_redundancy", { enabled: redundancy });
      renderState();
      if (initial.identity_error) toast(initial.identity_error, true);
    }

    window.matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => {
      if (appearance.theme === "auto") applyAppearance();
    });

    // rAF is suspended while the window starts hidden, so signal readiness
    // from a plain timer; the Rust side keeps its own fallback timer too.
    setTimeout(() => {
      call("frontend_ready");
    }, 0);
  }

  boot();
})();
