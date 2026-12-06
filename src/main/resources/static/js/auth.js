/* ==========================================================================
   SmartCart — sign in / create account pages (login.html, signup.html)
   Animated stage, live validation, and the two form submissions.
   Needs layout.js (icon, logoMark) and app.js (API, postJson) loaded first.
   ========================================================================== */
(function () {
  const PAGE_NAME = document.body.dataset.page;
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const $ = id => document.getElementById(id);
  const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

  /* ---------------- Stage ---------------- */
  document.querySelectorAll("[data-brand]").forEach(el => {
    el.innerHTML = logoMark(32) + '<span class="brand-name">SmartCart</span>';
  });

  // Headline word that swaps every few seconds.
  document.querySelectorAll("[data-rotate]").forEach(box => {
    const words = box.dataset.rotate.split(",");
    box.innerHTML = words.map(w => `<span>${escapeHtml(w)}</span>`).join("");
    const items = [...box.children];
    let i = 0;
    items[0].classList.add("on");
    if (reduceMotion || items.length < 2) return;
    setInterval(() => {
      const cur = items[i];
      i = (i + 1) % items.length;
      const next = items[i];
      cur.classList.remove("on");
      cur.classList.add("off");
      next.classList.remove("off");
      void next.offsetWidth;
      next.classList.add("on");
      setTimeout(() => cur.classList.remove("off"), 650);
    }, 2600);
  });

  // Feature ticker under the headline.
  document.querySelectorAll("[data-ticker]").forEach(box => {
    const items = [...box.children];
    let i = 0;
    items[0].classList.add("on");
    if (reduceMotion || items.length < 2) return;
    setInterval(() => {
      const cur = items[i];
      i = (i + 1) % items.length;
      cur.classList.replace("on", "off");
      items[i].classList.remove("off");
      void items[i].offsetWidth;
      items[i].classList.add("on");
      setTimeout(() => cur.classList.remove("off"), 600);
    }, 3200);
  });

  // Product cards tilt with the mouse.
  const stage = document.querySelector(".au-stage");
  const tilt = document.querySelector("[data-parallax]");
  if (stage && tilt && !reduceMotion && window.matchMedia("(pointer: fine)").matches) {
    let raf = 0;
    stage.addEventListener("mousemove", e => {
      const r = stage.getBoundingClientRect();
      const x = (e.clientX - r.left) / r.width - 0.5;
      const y = (e.clientY - r.top) / r.height - 0.5;
      cancelAnimationFrame(raf);
      raf = requestAnimationFrame(() => {
        tilt.style.transform = `rotateY(${x * 16}deg) rotateX(${-y * 12}deg) translateX(${x * 14}px)`;
      });
    });
    stage.addEventListener("mouseleave", () => { tilt.style.transform = ""; });
  }

  /* ---------------- Sign in / Create account switch ---------------- */
  const sw = document.querySelector(".au-switch");
  document.querySelectorAll("a[data-switch]").forEach(a => {
    a.addEventListener("click", e => {
      if (e.metaKey || e.ctrlKey || e.shiftKey || e.button !== 0) return;
      e.preventDefault();
      // Carry a typed email across so the visitor doesn't have to type it twice.
      const em = $("email")?.value.trim();
      try { if (em) sessionStorage.setItem("prefillEmail", em); } catch (_) {}
      sw?.classList.add("leaving");
      setTimeout(() => { window.location.href = a.getAttribute("href"); }, reduceMotion ? 0 : 230);
    });
  });
  // Coming back with the browser's back button: reset the pill.
  window.addEventListener("pageshow", () => sw?.classList.remove("leaving"));

  /* ---------------- Form helpers ---------------- */
  document.querySelectorAll("[data-eye]").forEach(btn => {
    btn.addEventListener("click", () => {
      const input = $(btn.dataset.eye);
      const show = input.type === "password";
      input.type = show ? "text" : "password";
      btn.classList.toggle("showing", show);
      btn.setAttribute("aria-label", show ? "Hide password" : "Show password");
      input.focus({ preventScroll: true });
    });
  });

  const caps = $("capsWarn");
  ["password", "confirmPassword"].forEach(id => {
    const input = $(id);
    if (!input || !caps) return;
    const check = e => caps.classList.toggle("show", !!(e.getModifierState && e.getModifierState("CapsLock")));
    input.addEventListener("keydown", check);
    input.addEventListener("keyup", check);
    input.addEventListener("blur", () => caps.classList.remove("show"));
  });

  // Spotlight that follows the cursor on the submit button.
  document.querySelectorAll(".au-submit").forEach(b => {
    b.addEventListener("mousemove", e => {
      const r = b.getBoundingClientRect();
      b.style.setProperty("--mx", `${e.clientX - r.left}px`);
      b.style.setProperty("--my", `${e.clientY - r.top}px`);
    });
  });

  const alertBox = $("authAlert");
  const card = document.querySelector(".au-card");
  function showError(html) {
    alertBox.innerHTML = icon("alert", 18) + `<span>${html}</span>`;
    alertBox.classList.remove("show");
    void alertBox.offsetWidth;
    alertBox.classList.add("show");
    if (!reduceMotion) {
      card.classList.remove("au-shake");
      void card.offsetWidth;
      card.classList.add("au-shake");
    }
  }
  function clearError() { alertBox.classList.remove("show"); }

  function mark(field, state) {          // state: true = ok, false = bad, null = neutral
    const box = field.closest(".au-field");
    if (!box) return;
    box.classList.toggle("ok", state === true);
    box.classList.toggle("bad", state === false);
  }

  function setBusy(btn, busy, label) {
    btn.disabled = busy;
    btn.classList.toggle("busy", busy);
    if (label) btn.querySelector(".label").textContent = label;
  }

  function nextPage(isAdmin) {
    if (isAdmin) return "admin.html";
    try {
      const saved = sessionStorage.getItem("afterLogin");
      sessionStorage.removeItem("afterLogin");
      // Only our own pages: never an arbitrary URL.
      if (saved && /^[a-z]+\.html(#[a-z-]+)?$/.test(saved)) return saved;
    } catch (_) {}
    return "index.html";
  }

  function succeed(btn, label, href, delay) {
    btn.classList.remove("busy");
    btn.classList.add("done");
    btn.querySelector(".label").textContent = label;
    setTimeout(() => { window.location.href = href; }, delay);
  }

  // Prefill an email carried over from the other page or from signup.
  try {
    const saved = sessionStorage.getItem("prefillEmail");
    if (saved && $("email") && !$("email").value) {
      $("email").value = saved;
      mark($("email"), EMAIL_RE.test(saved));
      sessionStorage.removeItem("prefillEmail");
    }
  } catch (_) {}

  /* ---------------- Sign in ---------------- */
  if (PAGE_NAME === "login") {
    const form = $("loginForm"), email = $("email"), pw = $("password"), btn = $("loginBtn");
    email.addEventListener("blur", () => { if (email.value.trim()) mark(email, EMAIL_RE.test(email.value.trim())); });
    email.addEventListener("input", () => { if (email.closest(".au-field").classList.contains("bad")) mark(email, EMAIL_RE.test(email.value.trim()) || null); });
    pw.addEventListener("input", () => { mark(pw, null); clearError(); });
    (email.value ? pw : email).focus({ preventScroll: true });

    form.addEventListener("submit", async e => {
      e.preventDefault();
      if (btn.disabled) return;
      clearError();
      const em = email.value.trim();
      if (!EMAIL_RE.test(em)) { mark(email, false); showError("Enter a valid email address."); email.focus(); return; }
      if (!pw.value) { mark(pw, false); showError("Enter your password."); pw.focus(); return; }

      setBusy(btn, true, "Signing in");
      const data = await postJson(`${API}/user/login`, { email: em, password: pw.value });
      if (data.error || data.success === false) {
        setBusy(btn, false, "Sign in");
        mark(pw, false);
        showError(escapeHtml(data.error || "Sign in failed. Please try again."));
        pw.select();
        return;
      }
      const first = (data.user && data.user.name || "").split(" ")[0];
      succeed(btn, first ? `Welcome back, ${first}` : "Signed in", nextPage(data.isAdmin === true), 650);
    });
  }

  /* ---------------- Create account ---------------- */
  if (PAGE_NAME === "signup") {
    const form = $("signupForm"), name = $("name"), email = $("email"), pw = $("password"),
          cpw = $("confirmPassword"), btn = $("signupBtn"), strength = $("strength"),
          strengthLabel = $("strengthLabel"), emailHint = $("emailHint"), confirmHint = $("confirmHint");

    const rules = {
      len: v => v.length >= 8,
      letter: v => /[A-Za-z]/.test(v),
      digit: v => /\d/.test(v)
    };
    const pwValid = v => rules.len(v) && rules.letter(v) && rules.digit(v);

    function score(v) {
      if (!v) return 0;
      let s = 0;
      if (v.length >= 8) s++;
      if (/[A-Za-z]/.test(v) && /\d/.test(v)) s++;
      if (/[a-z]/.test(v) && /[A-Z]/.test(v)) s++;
      if (/[^A-Za-z0-9]/.test(v) || v.length >= 14) s++;
      if (!pwValid(v)) s = Math.min(s, 1);   // can't look "strong" until the rules are met
      return Math.max(1, s);
    }
    const LABELS = ["", "Too weak", "Okay", "Good", "Strong"];

    function updatePassword() {
      const v = pw.value;
      Object.entries(rules).forEach(([k, fn]) =>
        strength.querySelector(`[data-rule="${k}"]`).classList.toggle("met", fn(v)));
      const s = score(v);
      strength.dataset.score = s;
      strengthLabel.textContent = LABELS[s];
      mark(pw, v ? (pwValid(v) ? true : null) : null);
      updateConfirm();
    }
    function updateConfirm(final) {
      if (!cpw.value) { mark(cpw, null); confirmHint.textContent = ""; return; }
      const same = cpw.value === pw.value;
      const typingPrefix = pw.value.startsWith(cpw.value);
      if (same && pwValid(pw.value)) { mark(cpw, true); confirmHint.textContent = ""; }
      else if (!same && (final || !typingPrefix)) { mark(cpw, false); confirmHint.textContent = "Passwords don't match yet."; }
      else { mark(cpw, null); confirmHint.textContent = ""; }
    }
    function checkEmail(final) {
      const v = email.value.trim();
      if (!v) { mark(email, null); emailHint.textContent = ""; return; }
      const ok = EMAIL_RE.test(v);
      if (ok) { mark(email, true); emailHint.textContent = ""; }
      else if (final) { mark(email, false); emailHint.textContent = "That doesn't look like an email address."; }
      else mark(email, null);
    }

    name.addEventListener("input", () => mark(name, name.value.trim().length >= 2 ? true : null));
    name.addEventListener("blur", () => { if (name.value.trim()) mark(name, name.value.trim().length >= 2); });
    email.addEventListener("input", () => { checkEmail(false); clearError(); });
    email.addEventListener("blur", () => checkEmail(true));
    pw.addEventListener("input", updatePassword);
    cpw.addEventListener("input", () => updateConfirm(false));
    cpw.addEventListener("blur", () => updateConfirm(true));
    if (email.value) checkEmail(false);
    name.focus({ preventScroll: true });

    form.addEventListener("submit", async e => {
      e.preventDefault();
      if (btn.disabled) return;
      clearError();
      const nm = name.value.trim(), em = email.value.trim(), p = pw.value;
      if (nm.length < 2) { mark(name, false); showError("Tell us your name."); name.focus(); return; }
      if (!EMAIL_RE.test(em)) { checkEmail(true); showError("Enter a valid email address."); email.focus(); return; }
      if (!pwValid(p)) { mark(pw, false); showError("Your password needs 8+ characters with at least one letter and one number."); pw.focus(); return; }
      if (cpw.value !== p) { updateConfirm(true); showError("The two passwords don't match."); cpw.focus(); return; }

      setBusy(btn, true, "Creating your account");
      const res = await postJson(`${API}/user/signup`, { name: nm, email: em, password: p });
      if (res.error || res.success === false) {
        setBusy(btn, false, "Create account");
        if (/already registered/i.test(res.error || "")) {
          mark(email, false);
          showError(`That email already has an account. <a href="login.html" data-goto-login style="text-decoration:underline;font-weight:600">Sign in instead</a>`);
          alertBox.querySelector("[data-goto-login]")?.addEventListener("click", () => {
            try { sessionStorage.setItem("prefillEmail", em); } catch (_) {}
          });
        } else {
          showError(escapeHtml(res.error || "Couldn't create your account. Please try again."));
        }
        return;
      }

      // Account exists now: sign straight in so there's no second form to fill.
      setBusy(btn, true, "Signing you in");
      const login = await postJson(`${API}/user/login`, { email: em, password: p });
      celebrate();
      if (login.error || login.success === false) {
        try { sessionStorage.setItem("prefillEmail", em); } catch (_) {}
        succeed(btn, "Account created", "login.html", 1400);
        return;
      }
      succeed(btn, `You're in, ${nm.split(" ")[0]}!`, nextPage(false), 1500);
    });
  }

  /* ---------------- Confetti (signup success) ---------------- */
  function celebrate() {
    if (reduceMotion) return;
    const c = document.createElement("canvas");
    c.className = "au-confetti";
    document.body.appendChild(c);
    const ctx = c.getContext("2d");
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const W = c.width = innerWidth * dpr, H = c.height = innerHeight * dpr;
    const btnRect = document.querySelector(".au-submit").getBoundingClientRect();
    const ox = (btnRect.left + btnRect.width / 2) * dpr, oy = btnRect.top * dpr;
    const colors = ["#d4ff3f", "#0b0b0f", "#2dd4bf", "#7c3aed", "#f59e0b", "#ffffff"];
    const parts = Array.from({ length: 140 }, () => {
      const a = -Math.PI / 2 + (Math.random() - 0.5) * 1.9;
      const v = (9 + Math.random() * 11) * dpr;
      return { x: ox, y: oy, vx: Math.cos(a) * v, vy: Math.sin(a) * v, w: (5 + Math.random() * 6) * dpr,
               h: (8 + Math.random() * 8) * dpr, r: Math.random() * 6, vr: (Math.random() - 0.5) * 0.35,
               c: colors[(Math.random() * colors.length) | 0] };
    });
    const start = performance.now();
    (function frame(t) {
      const life = (t - start) / 1600;
      ctx.clearRect(0, 0, W, H);
      parts.forEach(p => {
        p.vy += 0.38 * dpr; p.vx *= 0.985; p.x += p.vx; p.y += p.vy; p.r += p.vr;
        ctx.save();
        ctx.globalAlpha = Math.max(0, 1 - life);
        ctx.translate(p.x, p.y); ctx.rotate(p.r);
        ctx.fillStyle = p.c; ctx.fillRect(-p.w / 2, -p.h / 2, p.w, p.h);
        ctx.restore();
      });
      if (life < 1) requestAnimationFrame(frame); else c.remove();
    })(start);
  }
})();
