/* ========================================================================
   SmartCart — shared layout: icons, header, footer, mobile nav, overlays.
   Loaded before app.js on every storefront page so the elements app.js
   expects (#cartCount, #wishCount, #userInfo, #toast, #logoutModal …) exist.
   ======================================================================== */

/* ---------- CSRF: every state-changing request carries the token ----------
   Spring Security puts the token in the XSRF-TOKEN cookie and expects it back
   in the X-XSRF-TOKEN header on POST / PUT / DELETE. Wrapping fetch once here
   covers every call in app.js, product.js and the inline page scripts. */
(function () {
  const nativeFetch = window.fetch.bind(window);
  const SAFE = ["GET", "HEAD", "OPTIONS"];

  function readToken() {
    const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : null;
  }

  function sameOrigin(input) {
    try {
      const url = new URL(typeof input === "string" ? input : input.url, location.href);
      return url.origin === location.origin;
    } catch (e) { return false; }
  }

  async function ensureToken() {
    if (readToken()) return readToken();
    // Any GET makes the server issue the cookie.
    await nativeFetch("api/user/me", { credentials: "same-origin" }).catch(() => {});
    return readToken();
  }

  window.fetch = async function (input, init) {
    init = init || {};
    const method = (init.method || (typeof input !== "string" && input.method) || "GET").toUpperCase();
    if (SAFE.includes(method) || !sameOrigin(input)) return nativeFetch(input, init);

    const send = async () => {
      const headers = new Headers(init.headers || {});
      const token = await ensureToken();
      if (token) headers.set("X-XSRF-TOKEN", token);
      return nativeFetch(input, { ...init, headers, credentials: "same-origin" });
    };
    let res = await send();
    // Token rotated (e.g. right after login/logout): fetch a fresh one and retry once.
    if (res.status === 403) {
      const before = readToken();
      await nativeFetch("api/user/me", { credentials: "same-origin" }).catch(() => {});
      if (readToken() && readToken() !== before) res = await send();
    }
    return res;
  };
})();

/* ---------- Icon set (Lucide-style, 24px stroke icons) ---------- */
const ICONS = {
  search: '<circle cx="11" cy="11" r="7"/><path d="m21 21-4.3-4.3"/>',
  heart: '<path d="M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z"/>',
  bag: '<path d="M6 2 3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4Z"/><path d="M3 6h18"/><path d="M16 10a4 4 0 0 1-8 0"/>',
  user: '<path d="M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/>',
  users: '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>',
  menu: '<path d="M4 6h16M4 12h16M4 18h16"/>',
  x: '<path d="M18 6 6 18M6 6l12 12"/>',
  arrowRight: '<path d="M5 12h14"/><path d="m12 5 7 7-7 7"/>',
  arrowLeft: '<path d="M19 12H5"/><path d="m12 19-7-7 7-7"/>',
  truck: '<path d="M14 18V6a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v11a1 1 0 0 0 1 1h2"/><path d="M15 18H9"/><path d="M19 18h2a1 1 0 0 0 1-1v-3.65a1 1 0 0 0-.22-.62l-3.48-4.35A1 1 0 0 0 17.52 8H14"/><circle cx="17" cy="18" r="2"/><circle cx="7" cy="18" r="2"/>',
  shield: '<path d="M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z"/><path d="m9 12 2 2 4-4"/>',
  rotate: '<path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"/><path d="M3 3v5h5"/>',
  star: '<path d="M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.122 2.122 0 0 0 1.597-1.16z"/>',
  sparkles: '<path d="M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z"/>',
  zap: '<path d="M4 14a1 1 0 0 1-.78-1.63l9.9-10.2a.5.5 0 0 1 .86.46l-1.92 6.02A1 1 0 0 0 13 10h7a1 1 0 0 1 .78 1.63l-9.9 10.2a.5.5 0 0 1-.86-.46l1.92-6.02A1 1 0 0 0 11 14z"/>',
  tag: '<path d="M12.586 2.586A2 2 0 0 0 11.172 2H4a2 2 0 0 0-2 2v7.172a2 2 0 0 0 .586 1.414l8.704 8.704a2.426 2.426 0 0 0 3.42 0l6.58-6.58a2.426 2.426 0 0 0 0-3.42z"/><circle cx="7.5" cy="7.5" r=".5" fill="currentColor"/>',
  package: '<path d="M11 21.73a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73z"/><path d="M12 22V12"/><path d="m3.3 7 8.7 5 8.7-5"/><path d="m7.5 4.27 9 5.15"/>',
  logout: '<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><path d="m16 17 5-5-5-5"/><path d="M21 12H9"/>',
  chevronDown: '<path d="m6 9 6 6 6-6"/>',
  chevronRight: '<path d="m9 18 6-6-6-6"/>',
  check: '<path d="M20 6 9 17l-5-5"/>',
  plus: '<path d="M5 12h14"/><path d="M12 5v14"/>',
  minus: '<path d="M5 12h14"/>',
  trash: '<path d="M3 6h18"/><path d="M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6"/><path d="M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2"/>',
  sliders: '<path d="M21 4h-7M10 4H3M21 12h-9M8 12H3M21 20h-5M12 20H3M14 2v4M8 10v4M16 18v4"/>',
  card: '<rect width="20" height="14" x="2" y="5" rx="2"/><path d="M2 10h20"/>',
  headphones: '<path d="M3 14h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a9 9 0 0 1 18 0v7a2 2 0 0 1-2 2h-1a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2h3"/>',
  mail: '<rect width="20" height="16" x="2" y="4" rx="2"/><path d="m22 7-8.97 5.7a1.94 1.94 0 0 1-2.06 0L2 7"/>',
  crown: '<path d="M11.562 3.266a.5.5 0 0 1 .876 0L15.39 8.87a1 1 0 0 0 1.516.294L21.183 5.5a.5.5 0 0 1 .798.519l-2.834 10.246a1 1 0 0 1-.956.734H5.81a1 1 0 0 1-.957-.734L2.02 6.02a.5.5 0 0 1 .798-.519l4.276 3.664a1 1 0 0 0 1.516-.294z"/><path d="M5 21h14"/>',
  percent: '<path d="M19 5 5 19"/><circle cx="6.5" cy="6.5" r="2.5"/><circle cx="17.5" cy="17.5" r="2.5"/>',
  gift: '<rect x="3" y="8" width="18" height="4" rx="1"/><path d="M12 8v13"/><path d="M19 12v7a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-7"/><path d="M7.5 8a2.5 2.5 0 0 1 0-5A4.8 8 0 0 1 12 8a4.8 8 0 0 1 4.5-5 2.5 2.5 0 0 1 0 5"/>',
  lock: '<rect width="18" height="11" x="3" y="11" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/>',
  mapPin: '<path d="M20 10c0 4.993-5.539 10.193-7.399 11.799a1 1 0 0 1-1.202 0C9.539 20.193 4 14.993 4 10a8 8 0 0 1 16 0"/><circle cx="12" cy="10" r="3"/>',
  phone: '<path d="M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72c.13.96.36 1.9.7 2.81a2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45c.91.34 1.85.57 2.81.7A2 2 0 0 1 22 16.92z"/>',
  chart: '<path d="M3 3v16a2 2 0 0 0 2 2h16"/><path d="M18 17V9"/><path d="M13 17V5"/><path d="M8 17v-3"/>',
  box: '<path d="M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z"/><path d="m3.3 7 8.7 5 8.7-5"/><path d="M12 22V12"/>',
  receipt: '<path d="M4 2v20l2-1 2 1 2-1 2 1 2-1 2 1 2-1 2 1V2l-2 1-2-1-2 1-2-1-2 1-2-1-2 1Z"/><path d="M16 8h-6a2 2 0 1 0 0 4h4a2 2 0 1 1 0 4H8"/><path d="M12 17.5v-11"/>',
  rupee: '<path d="M6 3h12"/><path d="M6 8h12"/><path d="m6 13 8.5 8"/><path d="M6 13h3"/><path d="M9 13c6.667 0 6.667-10 0-10"/>',
  edit: '<path d="M12 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7"/><path d="M18.375 2.625a1 1 0 0 1 3 3l-9.013 9.014a2 2 0 0 1-.853.505l-2.873.84a.5.5 0 0 1-.62-.62l.84-2.873a2 2 0 0 1 .506-.852z"/>',
  grid: '<rect width="7" height="7" x="3" y="3" rx="1"/><rect width="7" height="7" x="14" y="3" rx="1"/><rect width="7" height="7" x="14" y="14" rx="1"/><rect width="7" height="7" x="3" y="14" rx="1"/>',
  cpu: '<rect width="16" height="16" x="4" y="4" rx="2"/><rect width="6" height="6" x="9" y="9" rx="1"/><path d="M15 2v2M15 20v2M2 15h2M2 9h2M20 15h2M20 9h2M9 2v2M9 20v2"/>',
  cable: '<path d="M17 21v-2a1 1 0 0 1-1-1v-1a2 2 0 0 1 2-2h2a2 2 0 0 1 2 2v1a1 1 0 0 1-1 1"/><path d="M19 15V6.5a1 1 0 0 0-7 0v11a1 1 0 0 1-7 0V9"/><path d="M21 21v-2h-4"/><path d="M3 5h4V3"/><path d="M7 5a1 1 0 0 1 1 1v1a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a1 1 0 0 1 1-1V3"/>',
  armchair: '<path d="M19 9V6a2 2 0 0 0-2-2H7a2 2 0 0 0-2 2v3"/><path d="M3 16a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-5a2 2 0 0 0-4 0v1.5a.5.5 0 0 1-.5.5h-9a.5.5 0 0 1-.5-.5V11a2 2 0 0 0-4 0z"/><path d="M5 18v2M19 18v2"/>',
  lamp: '<path d="M8 2h8l4 10H4L8 2Z"/><path d="M12 12v6"/><path d="M8 22v-2c0-1.1.9-2 2-2h4a2 2 0 0 1 2 2v2H8Z"/>',
  pen: '<path d="M12 20h9"/><path d="M16.376 3.622a1 1 0 0 1 3.002 3.002L7.368 18.635a2 2 0 0 1-.855.506l-2.872.838a.5.5 0 0 1-.62-.62l.838-2.872a2 2 0 0 1 .506-.854z"/>',
  github: '<path d="M15 22v-4a4.8 4.8 0 0 0-1-3.5c3 0 6-2 6-5.5.08-1.25-.27-2.48-1-3.5.28-1.15.28-2.35 0-3.5 0 0-1 0-3 1.5-2.64-.5-5.36-.5-8 0C6 2 5 2 5 2c-.3 1.15-.3 2.35 0 3.5A5.403 5.403 0 0 0 4 9c0 3.5 3 5.5 6 5.5-.39.49-.68 1.05-.85 1.65-.17.6-.22 1.23-.15 1.85v4"/><path d="M9 18c-4.51 2-5-2-7-2"/>',
  linkedin: '<path d="M16 8a6 6 0 0 1 6 6v7h-4v-7a2 2 0 0 0-2-2 2 2 0 0 0-2 2v7h-4v-7a6 6 0 0 1 6-6z"/><rect width="4" height="12" x="2" y="9"/><circle cx="4" cy="4" r="2"/>',
  instagram: '<rect width="20" height="20" x="2" y="2" rx="5" ry="5"/><path d="M16 11.37A4 4 0 1 1 12.63 8 4 4 0 0 1 16 11.37z"/><line x1="17.5" x2="17.51" y1="6.5" y2="6.5"/>',
  twitter: '<path d="M4 4l11.733 16H20L8.267 4z"/><path d="M4 20l6.768-6.768M13.232 10.768 20 4"/>',
  clock: '<circle cx="12" cy="12" r="10"/><path d="M12 6v6l4 2"/>',
  alert: '<circle cx="12" cy="12" r="10"/><path d="M12 8v4"/><path d="M12 16h.01"/>',
  info: '<circle cx="12" cy="12" r="10"/><path d="M12 16v-4"/><path d="M12 8h.01"/>',
  eye: '<path d="M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0"/><circle cx="12" cy="12" r="3"/>',
  eyeOff: '<path d="M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.747 10.747 0 0 1-1.444 2.49"/><path d="M14.084 14.158a3 3 0 0 1-4.242-4.242"/><path d="M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143"/><path d="m2 2 20 20"/>',
  home: '<path d="M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8"/><path d="M3 10a2 2 0 0 1 .709-1.528l7-5.999a2 2 0 0 1 2.582 0l7 5.999A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
  download: '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><path d="m7 10 5 5 5-5"/><path d="M12 15V3"/>',
  trendUp: '<path d="m22 7-8.5 8.5-5-5L2 17"/><path d="M16 7h6v6"/>',
  trendDown: '<path d="m22 17-8.5-8.5-5 5L2 7"/><path d="M16 17h6v-6"/>',
  layout: '<rect width="7" height="9" x="3" y="3" rx="1"/><rect width="7" height="5" x="14" y="3" rx="1"/><rect width="7" height="9" x="14" y="12" rx="1"/><rect width="7" height="5" x="3" y="16" rx="1"/>',
};

function icon(name, size = 20, extra = "") {
  const body = ICONS[name] || "";
  return `<svg class="ic ${extra}" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${body}</svg>`;
}

function logoMark(size = 30) {
  return `<span class="logo-mark" style="width:${size}px;height:${size}px">
    <svg viewBox="0 0 32 32" width="${size}" height="${size}" aria-hidden="true">
      <rect width="32" height="32" rx="9" fill="#0b0b0f"/>
      <path d="M9 11h2.2l2 9.2h8.4l1.8-6.6H12.4" fill="none" stroke="#d4ff3f" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>
      <circle cx="14.4" cy="23.6" r="1.4" fill="#d4ff3f"/><circle cx="20.6" cy="23.6" r="1.4" fill="#d4ff3f"/>
    </svg></span>`;
}

/* ---------- Product copy for the seed catalog ----------
   The database has no description column yet, so the storefront keeps
   short marketing copy here and falls back to a generic line. */
const SC_META = {
  P101: { tagline: "Silent clicks. 18-month battery.", desc: "A low-profile 2.4 GHz wireless mouse with silent switches, a 1600 DPI sensor and an ergonomic shape that disappears in your hand.", highlights: ["2.4 GHz nano receiver", "Silent click switches", "Up to 18 months battery"] },
  P102: { tagline: "Tactile keys, built to last.", desc: "Full-size mechanical keyboard with hot-swappable tactile switches, PBT keycaps and per-key white backlighting for late-night sessions.", highlights: ["Hot-swappable switches", "Double-shot PBT keycaps", "USB-C, detachable cable"] },
  P103: { tagline: "Fast charge. Braided tough.", desc: "1.5 m nylon-braided USB-C cable rated for 60 W fast charging and 480 Mbps data, tested to 20,000 bends.", highlights: ["60 W power delivery", "Nylon braided", "20,000+ bend lifespan"] },
  P104: { tagline: "Eye-level. Neck-friendly.", desc: "Aluminium laptop stand with six height settings that lifts your screen to eye level and keeps your laptop cool.", highlights: ["6 adjustable heights", "Aircraft-grade aluminium", "Folds flat for travel"] },
  P105: { tagline: "Look sharp on every call.", desc: "1080p webcam with auto light correction and dual noise-cancelling mics, plus a built-in privacy shutter.", highlights: ["Full HD 1080p / 30fps", "Dual noise-cancelling mics", "Privacy shutter"] },
  P106: { tagline: "Deep bass, all-day comfort.", desc: "Over-ear wireless headphones with active noise cancellation, 40-hour battery and plush memory-foam cushions.", highlights: ["Active noise cancellation", "40-hour battery", "Bluetooth 5.3 multipoint"] },
  P107: { tagline: "Sit better for longer.", desc: "Ergonomic mesh office chair with adjustable lumbar support, 3D armrests and a 135° recline lock.", highlights: ["Adjustable lumbar support", "Breathable mesh back", "135° recline"] },
  P108: { tagline: "Light that adapts to you.", desc: "LED desk lamp with five colour temperatures, stepless dimming and a USB charging port in the base.", highlights: ["5 colour modes", "Flicker-free LED", "USB charging port"] },
  P109: { tagline: "Ideas deserve good paper.", desc: "A5 hardbound dotted notebook with 192 pages of 100 gsm ink-proof paper and a lay-flat binding.", highlights: ["192 dotted pages", "100 gsm paper", "Lay-flat binding"] },
  P110: { tagline: "Carry everything, beautifully.", desc: "Water-resistant 25 L backpack with a padded 15.6\" laptop sleeve, hidden anti-theft pocket and USB pass-through.", highlights: ["Fits 15.6\" laptops", "Water-resistant fabric", "Anti-theft back pocket"] },
  P111: { tagline: "Cold for 24h. Hot for 12h.", desc: "Double-walled stainless steel bottle that keeps drinks cold for 24 hours and hot for 12, with a leak-proof lid.", highlights: ["750 ml capacity", "Vacuum insulated", "BPA-free, leak-proof"] },
  P112: { tagline: "Every pixel, crystal clear.", desc: "24-inch Full HD IPS monitor with 75 Hz refresh, 99% sRGB colour and ultra-thin bezels for multi-screen setups.", highlights: ["24\" IPS, 1080p", "75 Hz, 5 ms", "99% sRGB colour"] },
  P113: { tagline: "Hands-free, at the right angle.", desc: "Adjustable aluminium phone stand that holds phones and small tablets steady for calls, recipes and video.", highlights: ["360° adjustable", "Fits 4\"–10\" devices", "Non-slip silicone pads"] },
  P114: { tagline: "Type in comfort all day.", desc: "Memory-foam keyboard wrist rest with a cooling gel layer and a non-slip rubber base.", highlights: ["Memory foam core", "Cooling gel layer", "Non-slip base"] },
  P115: { tagline: "Your desk, upgraded.", desc: "Extra-large 90 × 40 cm desk mat with stitched edges, a smooth micro-weave surface and water-resistant coating.", highlights: ["90 × 40 cm", "Stitched anti-fray edges", "Water-resistant"] },
};
function productMeta(p) {
  return SC_META[p.productId] || {
    tagline: `Quality ${p.category ? p.category.toLowerCase() : "gear"}, fairly priced.`,
    desc: `A dependable ${escapeHtmlL(p.category || "product")} pick from the SmartCart catalogue, backed by 7-day returns and fast delivery.`,
    highlights: ["7-day easy returns", "1-year warranty", "Ships in 24 hours"],
  };
}
function escapeHtmlL(s) {
  return String(s || "").replace(/[<>&'"]/g, c => ({ "<": "&lt;", ">": "&gt;", "&": "&amp;", "'": "&#39;", '"': "&quot;" }[c]));
}

const CATEGORY_ICON = { Electronics: "cpu", Accessories: "cable", Furniture: "armchair", Home: "lamp", Stationery: "pen" };

/* ---------- Header / footer ---------- */
function renderSiteHeader() {
  const host = document.getElementById("site-header");
  if (!host) return;
  const page = document.body.dataset.page || "";
  const link = (href, label, key) =>
    `<a href="${href}" class="nav-link ${page === key ? "is-active" : ""}">${label}</a>`;

  host.outerHTML = `
  <div class="announce">
    <div class="container announce-inner">
      <span>${icon("truck", 15)} Free delivery on all orders</span>
      <span class="announce-sep"></span>
      <span>${icon("percent", 15)} Use <b>SAVE10</b> for 10% off over ₹3,000</span>
      <span class="announce-sep hide-sm"></span>
      <span class="hide-sm">${icon("rotate", 15)} 7-day easy returns</span>
    </div>
  </div>
  <header class="site-header" id="siteHeader">
    <div class="container header-inner">
      <button class="icon-btn only-mobile" id="navToggle" aria-label="Open menu">${icon("menu", 22)}</button>
      <a href="index.html" class="brand">${logoMark(30)}<span class="brand-name">SmartCart</span></a>
      <nav class="main-nav">
        ${link("index.html#shop", "Shop", "products")}
        ${link("index.html#categories", "Categories", "")}
        ${link("profile.html#membership", "Membership", "")}
        ${link("profile.html", "Orders", "profile")}
      </nav>
      <div class="header-actions">
        <a href="index.html#shop" class="icon-btn hide-sm" aria-label="Search" onclick="focusSearch(event)">${icon("search", 20)}</a>
        <a href="wishlist.html" class="icon-btn" id="wishlistNav" aria-label="Wishlist">
          ${icon("heart", 20)}<span id="wishCount" class="dot-badge" style="display:none;">0</span>
        </a>
        <a href="cart.html" class="icon-btn" aria-label="Cart">
          ${icon("bag", 20)}<span id="cartCount" class="dot-badge">0</span>
        </a>
        <a href="profile.html" id="userInfo" class="user-chip" style="display:none;"></a>
        <a href="login.html" id="loginLink" class="btn btn-ghost btn-sm hide-sm">Sign in</a>
        <a href="signup.html" id="signupLink" class="btn btn-dark btn-sm">Join free</a>
        <a href="#" id="logoutLink" class="icon-btn hide-sm" style="display:none;" aria-label="Log out" onclick="logout(); return false;">${icon("logout", 19)}</a>
      </div>
    </div>
  </header>
  <div class="drawer" id="navDrawer" aria-hidden="true">
    <div class="drawer-panel">
      <div class="drawer-head">
        <a href="index.html" class="brand">${logoMark(28)}<span class="brand-name">SmartCart</span></a>
        <button class="icon-btn" id="navClose" aria-label="Close menu">${icon("x", 22)}</button>
      </div>
      <nav class="drawer-nav">
        <a href="index.html#shop">${icon("grid", 19)} Shop all</a>
        <a href="index.html#categories">${icon("tag", 19)} Categories</a>
        <a href="wishlist.html">${icon("heart", 19)} Wishlist</a>
        <a href="cart.html">${icon("bag", 19)} Cart</a>
        <a href="profile.html">${icon("package", 19)} My orders</a>
        <a href="profile.html#membership">${icon("crown", 19)} Membership</a>
      </nav>
      <div class="drawer-foot">
        <a href="signup.html" class="btn btn-dark btn-block" id="drawerSignup">Create free account</a>
        <a href="login.html" class="btn btn-ghost btn-block" id="drawerLogin">Sign in</a>
        <button class="btn btn-ghost btn-block" id="drawerLogout" style="display:none;" onclick="logout()">${icon("logout", 18)} Log out</button>
      </div>
    </div>
  </div>`;
}

function renderSiteFooter() {
  const host = document.getElementById("site-footer");
  if (!host) return;
  const year = new Date().getFullYear();
  host.outerHTML = `
  <footer class="site-footer">
    <div class="container">
      <div class="footer-cta">
        <div>
          <h3>Get early access to drops &amp; deals</h3>
          <p>One email a week. New arrivals, member-only coupons, no spam.</p>
        </div>
        <form class="newsletter" onsubmit="subscribeNewsletter(event)">
          <span class="newsletter-ic">${icon("mail", 18)}</span>
          <input type="email" required placeholder="you@example.com" aria-label="Email address">
          <button class="btn btn-lime" type="submit">Subscribe</button>
        </form>
      </div>

      <div class="footer-grid">
        <div class="footer-brand">
          <a href="index.html" class="brand brand-light">${logoMark(32)}<span class="brand-name">SmartCart</span></a>
          <p>Smarter shopping for your workspace. Stacked discounts, member pricing and checkout that just works.</p>
          <div class="socials">
            <a href="#" aria-label="Instagram">${icon("instagram", 18)}</a>
            <a href="#" aria-label="X">${icon("twitter", 18)}</a>
            <a href="#" aria-label="LinkedIn">${icon("linkedin", 18)}</a>
            <a href="#" aria-label="GitHub">${icon("github", 18)}</a>
          </div>
        </div>
        <div>
          <h4>Shop</h4>
          <a href="index.html#shop" onclick="footerCategory(event,'Electronics')">Electronics</a>
          <a href="index.html#shop" onclick="footerCategory(event,'Accessories')">Accessories</a>
          <a href="index.html#shop" onclick="footerCategory(event,'Furniture')">Furniture</a>
          <a href="index.html#shop" onclick="footerCategory(event,'Home')">Home</a>
          <a href="index.html#shop" onclick="footerCategory(event,'Stationery')">Stationery</a>
        </div>
        <div>
          <h4>Account</h4>
          <a href="profile.html">My orders</a>
          <a href="wishlist.html">Wishlist</a>
          <a href="profile.html#membership">Membership</a>
          <a href="cart.html">Cart</a>
          <a href="login.html">Sign in</a>
        </div>
        <div>
          <h4>Help</h4>
          <a href="#">Shipping &amp; delivery</a>
          <a href="#">Returns &amp; refunds</a>
          <a href="#">Payment options</a>
          <a href="#">Contact support</a>
          <a href="#">FAQs</a>
        </div>
        <div class="footer-contact">
          <h4>Contact</h4>
          <p>${icon("mail", 16)} support@smartcart.example</p>
          <p>${icon("phone", 16)} 1800-000-0000</p>
          <p>${icon("mapPin", 16)} Bengaluru, India</p>
        </div>
      </div>

      <div class="footer-bottom">
        <span>© ${year} SmartCart. All rights reserved.</span>
        <div class="pay-badges">
          <span>UPI</span><span>VISA</span><span>Mastercard</span><span>RuPay</span><span>COD</span>
        </div>
        <span class="footer-links"><a href="#">Privacy</a><a href="#">Terms</a><a href="#">Cookies</a></span>
      </div>
    </div>
  </footer>`;
}

function renderGlobalOverlays() {
  if (!document.getElementById("toast")) {
    const t = document.createElement("div");
    t.id = "toast";
    document.body.appendChild(t);
  }
  if (!document.getElementById("logoutModal") && document.body.dataset.page !== "admin") {
    const m = document.createElement("div");
    m.id = "logoutModal";
    m.className = "modal-overlay";
    m.innerHTML = `
      <div class="modal-box">
        <div class="modal-icon">${icon("logout", 26)}</div>
        <h3 class="modal-title">Log out?</h3>
        <p class="modal-message">You'll need to sign in again to see your orders. Your cart will be cleared.</p>
        <div class="modal-actions">
          <button class="modal-btn cancel" onclick="cancelLogout()">Stay signed in</button>
          <button class="modal-btn confirm" onclick="confirmLogout()">Log out</button>
        </div>
      </div>`;
    document.body.appendChild(m);
  }
}

/* ---------- Behaviour ---------- */
function initLayoutBehaviour() {
  const header = document.getElementById("siteHeader");
  if (header) {
    const onScroll = () => header.classList.toggle("is-scrolled", window.scrollY > 8);
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
  }
  const drawer = document.getElementById("navDrawer");
  const open = () => { drawer?.classList.add("open"); document.body.style.overflow = "hidden"; };
  const close = () => { drawer?.classList.remove("open"); document.body.style.overflow = ""; };
  document.getElementById("navToggle")?.addEventListener("click", open);
  document.getElementById("navClose")?.addEventListener("click", close);
  drawer?.addEventListener("click", e => { if (e.target === drawer) close(); });
  drawer?.querySelectorAll("a").forEach(a => a.addEventListener("click", close));
}

function focusSearch(e) {
  const input = document.getElementById("searchInput");
  if (!input) return; // other pages: follow the link to index.html#shop
  e.preventDefault();
  document.getElementById("shop")?.scrollIntoView({ behavior: "smooth" });
  setTimeout(() => input.focus({ preventScroll: true }), 350);
}

function footerCategory(e, cat) {
  if (typeof selectCategory === "function" && document.getElementById("productList")) {
    e.preventDefault();
    selectCategory(cat);
    document.getElementById("shop")?.scrollIntoView({ behavior: "smooth" });
  } else {
    try { sessionStorage.setItem("sc_cat", cat); } catch (_) {}
  }
}

function subscribeNewsletter(e) {
  e.preventDefault();
  e.target.reset();
  if (typeof showToast === "function") showToast("You're on the list. Watch your inbox!");
}

/* Any element with data-icon="name" [data-size="18"] gets that SVG icon. */
function hydrateIcons(root = document) {
  root.querySelectorAll("[data-icon]").forEach(el => {
    if (el.dataset.iconDone) return;
    el.innerHTML = icon(el.dataset.icon, Number(el.dataset.size) || 20);
    el.dataset.iconDone = "1";
  });
}

/* "/" focuses the shop search from anywhere on the page. */
document.addEventListener("keydown", e => {
  const tag = (document.activeElement && document.activeElement.tagName) || "";
  if (e.key === "/" && !/INPUT|TEXTAREA|SELECT/.test(tag)) {
    const s = document.getElementById("searchInput");
    if (s) { e.preventDefault(); s.focus(); }
  }
});

renderSiteHeader();
renderSiteFooter();
hydrateIcons();
renderGlobalOverlays();
initLayoutBehaviour();
