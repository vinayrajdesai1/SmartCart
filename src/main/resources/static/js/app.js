/* ========================================================================
   SmartCart — unified frontend logic
   ======================================================================== */

const API = "api";
const PAGE = document.body.dataset.page || "products";

let CURRENT_USER = null;
let USER_LOAD_PROMISE = null;

let ALL_PRODUCTS = [];
let CURRENT_CATEGORY = "all";
let CURRENT_SEARCH = "";

let ADMIN_CACHE = { products: [], orders: [] };
let ADMIN_FILTERED_PRODUCTS = [];
let ADMIN_FILTERED_ORDERS = [];

/* Reviews state */
let MY_REVIEWS = [];
let PRODUCT_RATINGS = {};

/* Wishlist state */
let MY_WISHLIST = [];

/* Filter + sort state */
let FILTER_STATE = {
  sort: "relevance",
  minPrice: null,
  maxPrice: null,
  minRating: 0,
  inStockOnly: false
};

/* Membership state */
let MY_MEMBERSHIP = null;
let MY_BILLING_HISTORY = [];

const TIER_PRICING = {
  REGULAR: { amount: 0,    label: "Free",          cycle: "forever" },
  PREMIUM: { amount: 999,  label: "₹999 / year",   cycle: "yearly"  },
  VIP:     { amount: 2999, label: "₹2,999 / year", cycle: "yearly"  }
};

/* ========================================================================
   UTILITIES
   ======================================================================== */
function showToast(msg, isError = false) {
  const t = document.getElementById("toast");
  if (!t) return alert(msg);

  const ic = typeof icon === "function"
    ? icon(isError ? "alert" : "check", 17)
    : (isError ? "⚠️" : "✓");
  t.innerHTML = `<span style="display:inline-flex;align-items:center;gap:10px;"><span style="display:inline-grid;place-items:center;width:24px;height:24px;border-radius:50%;background:${isError ? "rgba(255,255,255,.18)" : "#d4ff3f"};color:${isError ? "#fff" : "#0b0b0f"}">${ic}</span>${escapeHtml(msg)}</span>`;

  t.style.background = isError ? "#e5484d" : "#0b0b0f";

  t.style.display = "block";

  t.style.animation = "none";
  void t.offsetWidth;
  t.style.animation = "";

  clearTimeout(window._toastTimer);
  window._toastTimer = setTimeout(() => { t.style.display = "none"; }, 3000);
}

function money(v) {
  const n = Number(v);
  if (!isFinite(n) || isNaN(n)) return "₹0";
  const whole = Math.abs(n - Math.round(n)) < 0.005;
  return "₹" + n.toLocaleString("en-IN", {
    minimumFractionDigits: whole ? 0 : 2,
    maximumFractionDigits: whole ? 0 : 2
  });
}

/* Price a VIP member pays before coupons/GST (10% tier discount). */
function vipPrice(p) { return Math.round(Number(p.price) * 0.9); }

function ic(name, size) {
  return typeof icon === "function" ? icon(name, size) : "";
}

/* Shared product card used by the shop grid, wishlist and "related" rows. */
function productCardHTML(p, opts = {}) {
  const outStock = p.stock <= 0;
  const lowStock = p.stock > 0 && p.stock <= 5;
  const inWish = MY_WISHLIST.includes(p.productId);
  const meta = typeof productMeta === "function" ? productMeta(p) : { tagline: "" };
  const flag = outStock ? `<span class="pill pill-red p-flag">Sold out</span>`
             : lowStock ? `<span class="pill pill-amber p-flag">Only ${p.stock} left</span>`
             : Number(p.price) >= 5000 ? `<span class="pill pill-dark p-flag">Premium pick</span>`
             : "";
  const href = `product.html?id=${encodeURIComponent(p.productId)}`;
  return `
    <article class="p-card" style="animation-delay:${(opts.index || 0) * 35}ms">
      <a class="p-media" href="${href}">
        <img src="${productImage(p)}" alt="${escapeHtml(p.name)}" loading="lazy"
             onerror="this.onerror=null;this.src='${productPlaceholder(p)}'">
        ${flag}
      </a>
      <button class="heart-btn ${inWish ? "active" : ""}" data-product="${p.productId}"
              onclick="event.stopPropagation(); toggleWishlist('${p.productId}', this)"
              aria-label="${inWish ? "Remove from wishlist" : "Add to wishlist"}">${ic("heart", 18)}</button>
      <div class="p-body">
        <div class="p-cat">${escapeHtml(p.category)}</div>
        <a class="p-title" href="${href}">${escapeHtml(p.name)}</a>
        <div class="p-tag">${escapeHtml(meta.tagline || "")}</div>
        <div class="card-rating" id="${opts.ratingPrefix || "rating"}-${p.productId}">
          ${renderStars(0, 13)}<span class="card-rating-count">&nbsp;</span>
        </div>
        <div class="p-foot">
          <div class="p-price">${money(p.price)}
            <span class="p-member">VIP <b>${money(vipPrice(p))}</b></span>
          </div>
          <button class="p-add" ${outStock ? "disabled" : ""} onclick="addToCart('${p.productId}')">
            ${outStock ? "Sold out" : `${ic("plus", 16)} Add`}
          </button>
        </div>
      </div>
    </article>`;
}

async function postJson(url, body, extraHeaders) {
  let res;
  try {
    res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...(extraHeaders || {}) },
      body: JSON.stringify(body || {})
    });
  } catch (e) {
    return { success: false, error: "Network error. Check your connection and try again." };
  }
  return readJson(res);
}

/** Parses a response as JSON; turns HTML error pages and empty bodies into {error}. */
async function readJson(res) {
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : {}; } catch (e) { data = null; }
  if (data === null || typeof data !== "object") {
    data = { error: res.ok ? "Unexpected response" : `Request failed (${res.status})` };
  }
  if (!res.ok) {
    if (res.status === 401 && !data.error) data.error = "Please sign in to continue";
    if (res.status === 403 && !data.error) data.error = "You don't have access to that";
    if (Array.isArray(data)) data = { error: `Request failed (${res.status})` };
    data.success = false;
    data.status = res.status;
  }
  return data;
}

function initials(name) {
  return (name || "?").split(" ").slice(0, 2).map(w => w[0]).join("").toUpperCase();
}

function tierClass(t) {
  t = (t || "REGULAR").toUpperCase();
  if (t === "VIP") return "tier-vip";
  if (t === "PREMIUM") return "tier-premium";
  return "tier-regular";
}

function escapeHtml(s) {
  return String(s || "").replace(/[<>&'"]/g, c => ({
    "<": "&lt;", ">": "&gt;", "&": "&amp;", "'": "&#39;", '"': "&quot;"
  }[c]));
}

/* ========================================================================
   SCROLL-REVEAL
   ======================================================================== */
function initScrollReveal() {
  const els = document.querySelectorAll(".reveal, .reveal-stagger");
  if (!els.length) return;
  if (!("IntersectionObserver" in window)) {
    els.forEach(el => el.classList.add("reveal-in"));
    return;
  }
  const observer = new IntersectionObserver((entries) => {
    entries.forEach(entry => {
      if (entry.isIntersecting) {
        entry.target.classList.add("reveal-in");
        observer.unobserve(entry.target);
      }
    });
  }, { threshold: 0.12, rootMargin: "0px 0px -60px 0px" });
  els.forEach(el => observer.observe(el));
}
function refreshScrollReveal() { initScrollReveal(); }

/* ========================================================================
   SKELETON LOADERS
   ======================================================================== */
function renderSkeletonCards(container, count = 8) {
  if (!container) return;
  container.innerHTML = "";
  for (let i = 0; i < count; i++) {
    const skel = document.createElement("div");
    skel.className = "skel-card";
    skel.innerHTML = `
      <div class="skel-card-img"></div>
      <div class="skel-card-body">
        <div class="skel-line w-90"></div>
        <div class="skel-line w-60"></div>
        <div class="skel-line w-40 tall"></div>
        <div class="skel-btn"></div>
      </div>`;
    container.appendChild(skel);
  }
}

function renderSkeletonReviews(container, count = 3) {
  if (!container) return;
  container.innerHTML = "";
  for (let i = 0; i < count; i++) {
    const skel = document.createElement("div");
    skel.style.cssText = `padding:16px;border:1px solid var(--line);border-radius:12px;background:#fff;margin-bottom:12px;`;
    skel.innerHTML = `
      <div style="display:flex;gap:12px;align-items:center;margin-bottom:12px;">
        <div class="skel-line" style="width:36px;height:36px;border-radius:50%;"></div>
        <div style="flex:1;">
          <div class="skel-line w-40" style="margin-bottom:6px;"></div>
          <div class="skel-line w-60" style="height:10px;"></div>
        </div>
      </div>
      <div class="skel-line w-100" style="margin-bottom:6px;"></div>
      <div class="skel-line w-80"></div>`;
    container.appendChild(skel);
  }
}

/* ========================================================================
   STAR RENDERING
   ======================================================================== */
function renderStars(rating, size = 14) {
  const r = Math.max(0, Math.min(5, Number(rating) || 0));
  const full = Math.floor(r);
  const hasHalf = (r - full) >= 0.25 && (r - full) < 0.75;
  const fullAdjusted = (r - full) >= 0.75 ? full + 1 : full;
  const halfAdjusted = (r - full) >= 0.75 ? false : hasHalf;
  let html = "";
  for (let i = 1; i <= 5; i++) {
    if (i <= fullAdjusted) html += `<span class="star-static filled">★</span>`;
    else if (i === fullAdjusted + 1 && halfAdjusted) html += `<span class="star-static half">★</span>`;
    else html += `<span class="star-static empty">★</span>`;
  }
  return `<span class="star-static-wrap" style="font-size:${size}px">${html}</span>`;
}

/* ========================================================================
   PRODUCT IMAGE
   ======================================================================== */
function productImage(product) { return `images/${product.productId}.jpg`; }

function productPlaceholder(product) {
  const catColors = {
    "Electronics": ["#3b82f6", "#1e40af"],
    "Accessories": ["#8b5cf6", "#6d28d9"],
    "Furniture":   ["#10b981", "#047857"],
    "Home":        ["#f59e0b", "#b45309"],
    "Stationery":  ["#06b6d4", "#0e7490"]
  };
  const [c1, c2] = catColors[product.category] || ["#6366f1", "#4338ca"];
  const ini = (product.name || "?").split(" ").slice(0, 2).map(w => w[0]).join("").toUpperCase();
  const svg =
    `<svg xmlns="http://www.w3.org/2000/svg" width="600" height="600" viewBox="0 0 600 600">` +
      `<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">` +
        `<stop offset="0%" stop-color="${c1}"/><stop offset="100%" stop-color="${c2}"/>` +
      `</linearGradient></defs>` +
      `<rect width="600" height="600" fill="url(#g)"/>` +
      `<text x="300" y="350" text-anchor="middle" fill="#ffffff" ` +
        `font-family="Inter,Arial,sans-serif" font-size="220" font-weight="900" opacity="0.95">${ini}</text>` +
    `</svg>`;
  return "data:image/svg+xml;charset=UTF-8," + encodeURIComponent(svg);
}

function attachImageFallback(imgEl, product) {
  if (!imgEl) return;
  if (imgEl.complete && imgEl.naturalWidth === 0 && imgEl.src) {
    imgEl.src = productPlaceholder(product);
    return;
  }
  imgEl.addEventListener("error", function handler() {
    imgEl.removeEventListener("error", handler);
    imgEl.onerror = null;
    imgEl.src = productPlaceholder(product);
  });
}

/* ========================================================================
   CART POPUP
   ======================================================================== */
function showCartPopup(product) {
  const existing = document.getElementById("cartPopup");
  if (existing) existing.remove();
  clearTimeout(window._cartPopupTimer);
  const p = typeof product === "object" && product ? product : { name: String(product || "Item") };
  const popup = document.createElement("div");
  popup.id = "cartPopup";
  popup.className = "cart-popup";
  popup.innerHTML = `
    <div class="cart-popup-head">
      ${p.productId ? `<img src="${productImage(p)}" alt="" onerror="this.onerror=null;this.src='${productPlaceholder(p)}'">` : ""}
      <div style="flex:1;min-width:0">
        <div class="cart-popup-title"><span class="cart-popup-check">${ic("check", 13)}</span>Added to your bag</div>
        <div class="cart-popup-product">${escapeHtml(p.name)}</div>
        ${p.price !== undefined ? `<div class="muted" style="font-size:13px">${money(p.price)}</div>` : ""}
      </div>
    </div>
    <div class="cart-popup-actions">
      <button class="btn btn-ghost btn-sm" onclick="hideCartPopup()">Keep shopping</button>
      <a class="btn btn-dark btn-sm" href="cart.html">View bag</a>
    </div>`;
  document.body.appendChild(popup);
  requestAnimationFrame(() => popup.classList.add("show"));
  window._cartPopupTimer = setTimeout(() => hideCartPopup(), 3000);
}
function hideCartPopup() {
  const popup = document.getElementById("cartPopup");
  if (!popup) return;
  popup.classList.remove("show");
  clearTimeout(window._cartPopupTimer);
  setTimeout(() => popup.remove(), 250);
}
function animateCartBadge() {
  const badge = document.getElementById("cartCount");
  if (!badge) return;
  badge.classList.remove("bump");
  void badge.offsetWidth;
  badge.classList.add("bump");
  setTimeout(() => badge.classList.remove("bump"), 400);
}

/* ========================================================================
   USER LOADING
   ======================================================================== */
async function fetchUser() {
  try {
    const res = await fetch(`${API}/user/me`);
    const data = await res.json();
    CURRENT_USER = data.loggedIn ? data.user : null;
    if (CURRENT_USER) CURRENT_USER.isAdmin = !!data.isAdmin;
  } catch (e) { CURRENT_USER = null; }
  return CURRENT_USER;
}
function ensureUserLoaded() {
  if (!USER_LOAD_PROMISE) USER_LOAD_PROMISE = fetchUser();
  return USER_LOAD_PROMISE;
}
async function loadUserHeader() {
  await ensureUserLoaded();
  const info = document.getElementById("userInfo");
  const login = document.getElementById("loginLink");
  const logout = document.getElementById("logoutLink");
  const dLogin = document.getElementById("drawerLogin");
  const dLogout = document.getElementById("drawerLogout");
  if (CURRENT_USER) {
    if (info) {
      const tier = (CURRENT_USER.customerType || "REGULAR").toUpperCase();
      info.innerHTML = `<span class="avatar-sm">${escapeHtml(initials(CURRENT_USER.name))}</span>` +
        `<span class="chip-text">${escapeHtml(CURRENT_USER.name.split(" ")[0])}</span>` +
        `<span class="tier-tag ${tierClass(tier)}">${tier}</span>`;
      info.style.display = "";
    }
    if (login) login.style.display = "none";
    document.getElementById("signupLink")?.style.setProperty("display", "none");
    document.getElementById("drawerSignup")?.style.setProperty("display", "none");
    if (logout) logout.style.display = "";
    if (dLogin) dLogin.style.display = "none";
    if (dLogout) dLogout.style.display = "";
  } else {
    if (info) { info.innerHTML = ""; info.style.display = "none"; }
    if (login) login.style.display = "";
    document.getElementById("signupLink")?.style.removeProperty("display");
    document.getElementById("drawerSignup")?.style.removeProperty("display");
    if (logout) logout.style.display = "none";
    if (dLogin) dLogin.style.display = "";
    if (dLogout) dLogout.style.display = "none";
  }
}
async function loadCartCount() {
  const el = document.getElementById("cartCount");
  if (!el) return;
  try {
    const res = await fetch(`${API}/cart`);
    const cart = await res.json();
    const count = (cart.items || []).reduce((s, it) => s + it.quantity, 0);
    el.textContent = count;
  } catch (e) {}
}
async function requireLogin() {
  await ensureUserLoaded();
  if (!CURRENT_USER) {
    showToast("Please login to continue", true);
    setTimeout(() => window.location.href = "login.html", 1200);
    return false;
  }
  return true;
}

/* ========================================================================
   LOGOUT
   ======================================================================== */
function logout() {
  const modal = document.getElementById("logoutModal");
  if (modal) modal.classList.add("show");
  else if (confirm("Are you sure you want to logout?")) confirmLogout();
}
function cancelLogout() {
  const modal = document.getElementById("logoutModal");
  if (modal) modal.classList.remove("show");
}
async function confirmLogout() {
  const modal = document.getElementById("logoutModal");
  if (modal) modal.classList.remove("show");
  await postJson(`${API}/user/logout`, {});
  CURRENT_USER = null;
  USER_LOAD_PROMISE = null;
  window.location.href = "index.html";
}

/* ========================================================================
   PAGE: PRODUCTS
   ======================================================================== */
async function loadProducts() {
  const container = document.getElementById("productList");
  renderSkeletonCards(container, 8);
  try {
    const res = await fetch(`${API}/products`);
    ALL_PRODUCTS = await res.json();
    renderCategoryCounts();
    let preset = null;
    try { preset = sessionStorage.getItem("sc_cat"); sessionStorage.removeItem("sc_cat"); } catch (_) {}
    if (preset) { selectCategory(preset); setTimeout(() => document.getElementById("shop")?.scrollIntoView(), 50); }
    else applyFilters();
  } catch (e) {
    if (container) container.innerHTML = `<div class="no-results"><h3>Failed to load products</h3></div>`;
  }
}

function applyFilters() {
  const term = (document.getElementById("searchInput")?.value || "").trim().toLowerCase();
  CURRENT_SEARCH = term;

  FILTER_STATE.sort        = document.getElementById("sortSelect")?.value || "relevance";
  FILTER_STATE.minPrice    = parseFloat(document.getElementById("priceMin")?.value) || null;
  FILTER_STATE.maxPrice    = parseFloat(document.getElementById("priceMax")?.value) || null;
  FILTER_STATE.inStockOnly = !!document.getElementById("inStockOnly")?.checked;

  let filtered = ALL_PRODUCTS.slice();

  if (CURRENT_CATEGORY !== "all") filtered = filtered.filter(p => p.category === CURRENT_CATEGORY);
  if (term) filtered = filtered.filter(p => p.name.toLowerCase().includes(term) || p.category.toLowerCase().includes(term));
  if (FILTER_STATE.minPrice != null) filtered = filtered.filter(p => Number(p.price) >= FILTER_STATE.minPrice);
  if (FILTER_STATE.maxPrice != null) filtered = filtered.filter(p => Number(p.price) <= FILTER_STATE.maxPrice);
  if (FILTER_STATE.inStockOnly) filtered = filtered.filter(p => p.stock > 0);
  if (FILTER_STATE.minRating > 0) {
    filtered = filtered.filter(p => {
      const r = PRODUCT_RATINGS[p.productId];
      return r && r.average >= FILTER_STATE.minRating;
    });
  }

  switch (FILTER_STATE.sort) {
    case "price-asc":  filtered.sort((a, b) => Number(a.price) - Number(b.price)); break;
    case "price-desc": filtered.sort((a, b) => Number(b.price) - Number(a.price)); break;
    case "name-asc":   filtered.sort((a, b) => a.name.localeCompare(b.name)); break;
    case "stock-desc": filtered.sort((a, b) => Number(b.stock) - Number(a.stock)); break;
    case "rating-desc":
      filtered.sort((a, b) => {
        const ra = PRODUCT_RATINGS[a.productId]?.average || 0;
        const rb = PRODUCT_RATINGS[b.productId]?.average || 0;
        return rb - ra;
      });
      break;
  }

  const container = document.getElementById("productList");
  if (!container) return;
  container.innerHTML = "";

  const countEl = document.getElementById("productCount");
  if (countEl) countEl.innerHTML = `Showing <b>${filtered.length}</b> of ${ALL_PRODUCTS.length} products`;

  const noResults = document.getElementById("noResults");
  if (noResults) noResults.style.display = filtered.length === 0 ? "block" : "none";

  renderActiveFilters();

  container.innerHTML = filtered.map((p, i) => productCardHTML(p, { index: i })).join("");

  filtered.forEach(p => {
    const ratingEl = document.getElementById(`rating-${p.productId}`);
    hydrateRatingEl(ratingEl, p.productId, 13).then(() => {
      if (FILTER_STATE.sort === "rating-desc" && !container._ratingResortPending) {
        container._ratingResortPending = true;
        setTimeout(() => {
          container._ratingResortPending = false;
          if (FILTER_STATE.sort === "rating-desc") applyFilters();
        }, 400);
      }
    });
  });

  refreshScrollReveal();
}

function setRatingFilter(minRating) {
  FILTER_STATE.minRating = minRating;
  document.querySelectorAll(".rating-chip").forEach(chip => {
    chip.classList.toggle("active", parseInt(chip.dataset.min, 10) === minRating);
  });
  applyFilters();
}

function clearAllFilters() {
  const sortSel = document.getElementById("sortSelect");
  const priceMin = document.getElementById("priceMin");
  const priceMax = document.getElementById("priceMax");
  const inStock = document.getElementById("inStockOnly");
  if (sortSel) sortSel.value = "relevance";
  if (priceMin) priceMin.value = "";
  if (priceMax) priceMax.value = "";
  if (inStock) inStock.checked = false;
  FILTER_STATE = { sort: "relevance", minPrice: null, maxPrice: null, minRating: 0, inStockOnly: false };
  document.querySelectorAll(".rating-chip").forEach(chip => {
    chip.classList.toggle("active", chip.dataset.min === "0");
  });
  const search = document.getElementById("searchInput");
  if (search) search.value = "";
  document.querySelectorAll(".quick-prices button").forEach(b => b.classList.remove("active"));
  selectCategory("all");
}

function selectCategory(cat) {
  CURRENT_CATEGORY = cat;
  document.querySelectorAll("[data-cat]").forEach(c => {
    c.classList.toggle("active", c.dataset.cat === cat);
  });
  applyFilters();
}

function setPriceRange(min, max, btn) {
  const a = document.getElementById("priceMin");
  const b = document.getElementById("priceMax");
  const isActive = btn && btn.classList.contains("active");
  document.querySelectorAll(".quick-prices button").forEach(x => x.classList.remove("active"));
  if (a) a.value = isActive || min == null ? "" : min;
  if (b) b.value = isActive || max == null ? "" : max;
  if (btn && !isActive) btn.classList.add("active");
  applyFilters();
}

function renderActiveFilters() {
  const box = document.getElementById("activeFilters");
  if (!box) return;
  const pills = [];
  const pill = (label, action) =>
    `<span class="af-pill">${escapeHtml(label)}<button onclick="${action}" aria-label="Remove filter">${ic("x", 12)}</button></span>`;
  if (CURRENT_CATEGORY !== "all") pills.push(pill(CURRENT_CATEGORY, "selectCategory('all')"));
  if (CURRENT_SEARCH) pills.push(pill(`“${CURRENT_SEARCH}”`, "clearSearch()"));
  if (FILTER_STATE.minPrice != null || FILTER_STATE.maxPrice != null) {
    const lo = FILTER_STATE.minPrice != null ? money(FILTER_STATE.minPrice) : "₹0";
    const hi = FILTER_STATE.maxPrice != null ? money(FILTER_STATE.maxPrice) : "any";
    pills.push(pill(`${lo} – ${hi}`, "setPriceRange(null,null)"));
  }
  if (FILTER_STATE.minRating > 0) pills.push(pill(`${FILTER_STATE.minRating}★ & up`, "setRatingFilter(0)"));
  if (FILTER_STATE.inStockOnly) pills.push(pill("In stock", "toggleInStock(false)"));
  box.innerHTML = pills.length
    ? pills.join("") + `<button class="af-clear" onclick="clearAllFilters()">Clear all</button>`
    : "";
  const badge = document.getElementById("filterCount");
  if (badge) { badge.textContent = pills.length; badge.style.display = pills.length ? "" : "none"; }
}

function clearSearch() {
  const s = document.getElementById("searchInput");
  if (s) s.value = "";
  applyFilters();
}
function toggleInStock(v) {
  const el = document.getElementById("inStockOnly");
  if (el) el.checked = v;
  applyFilters();
}
function toggleFilters(open) {
  document.body.classList.toggle("filters-open", open);
}

/* Category counts in sidebar + homepage tiles */
function renderCategoryCounts() {
  const counts = {};
  ALL_PRODUCTS.forEach(p => { counts[p.category] = (counts[p.category] || 0) + 1; });
  document.querySelectorAll("[data-count-for]").forEach(el => {
    const cat = el.dataset.countFor;
    const n = cat === "all" ? ALL_PRODUCTS.length : (counts[cat] || 0);
    el.textContent = el.dataset.countStyle === "long" ? `${n} product${n !== 1 ? "s" : ""}` : n;
  });
  const statEl = document.getElementById("heroProductCount");
  if (statEl) statEl.textContent = ALL_PRODUCTS.length + "+";
}

function shopCategory(cat) {
  selectCategory(cat);
  document.getElementById("shop")?.scrollIntoView({ behavior: "smooth" });
}

async function addToCart(productId, qty = 1) {
  const data = await postJson(`${API}/cart/add`, { productId, quantity: qty });
  if (data.error) { showToast(data.error, true); return false; }
  let product = ALL_PRODUCTS.find(p => p.productId === productId)
             || (window.CURRENT_PRODUCT && window.CURRENT_PRODUCT.productId === productId ? window.CURRENT_PRODUCT : null);
  showCartPopup(product || { name: "Item" });
  loadCartCount();
  animateCartBadge();
  return true;
}

/* ========================================================================
   PAGE: CART
   ======================================================================== */
async function refreshCart() {
  const res = await fetch(`${API}/cart`);
  const cart = await res.json();
  const box = document.getElementById("cartItems");
  if (!box) return;
  box.innerHTML = "";

  const items = cart.items || [];
  const totalCount = items.reduce((s, it) => s + it.quantity, 0);
  const cartCount = document.getElementById("cartCount");
  if (cartCount) cartCount.textContent = totalCount;
  const itemCountEl = document.getElementById("itemCount");
  if (itemCountEl) itemCountEl.textContent = totalCount;

  const custTypeEl = document.getElementById("custType");
  if (custTypeEl) custTypeEl.textContent = cart.customerType || "REGULAR";

  const sideBox = document.querySelector(".side-box");
  const cartFooter = document.querySelector(".cart-footer");

  const layout = document.getElementById("cartLayout");
  const emptyBox = document.getElementById("cartEmpty");
  const titleCount = document.getElementById("cartTitleCount");
  if (titleCount) titleCount.textContent = totalCount ? `(${totalCount})` : "";

  if (items.length === 0) {
    if (layout && emptyBox) {
      layout.style.display = "none";
      emptyBox.style.display = "";
    } else {
      box.innerHTML = `<div class="empty-cart"><h3>Your bag is empty</h3>
        <p>Looks like you haven't added anything yet.</p>
        <a href="index.html#shop" class="btn btn-dark">Start shopping</a></div>`;
    }
    if (sideBox) sideBox.style.display = "none";
    if (cartFooter) cartFooter.style.display = "none";
    return;
  }
  if (layout) layout.style.display = "";
  if (emptyBox) emptyBox.style.display = "none";
  if (sideBox) sideBox.style.display = "";
  if (cartFooter) cartFooter.style.display = "";

  let subtotal = 0;
  items.forEach(it => {
    const p = it.product;
    subtotal += p.price * it.quantity;
    const low = p.stock > 0 && p.stock <= 5;
    const href = `product.html?id=${encodeURIComponent(p.productId)}`;
    const row = document.createElement("div");
    row.className = "cart-row";
    row.innerHTML = `
      <a href="${href}"><img class="cart-img" src="${productImage(p)}" alt="${escapeHtml(p.name)}"></a>
      <div class="cart-info">
        <a class="cart-title" href="${href}">${escapeHtml(p.name)}</a>
        <div class="cart-cat">${escapeHtml(p.category)}</div>
        <div class="cart-unit">${money(p.price)} each
          ${it.quantity >= 5 ? `<span class="pill pill-green" style="height:22px;margin-left:8px">Bulk 5% off</span>`
            : low ? `<span class="qty-badge qty-low">Only ${p.stock} left</span>` : ""}
        </div>
      </div>
      <div class="cart-qty">
        <button onclick="updateQty('${p.productId}', ${it.quantity - 1})" aria-label="Decrease">${ic(it.quantity === 1 ? "trash" : "minus", 15)}</button>
        <span>${it.quantity}</span>
        <button onclick="updateQty('${p.productId}', ${it.quantity + 1})" aria-label="Increase">${ic("plus", 15)}</button>
      </div>
      <div class="cart-line-total">${money(p.price * it.quantity)}</div>
      <button class="cart-del" onclick="removeItem('${p.productId}')" aria-label="Remove">${ic("x", 18)}</button>
    `;
    attachImageFallback(row.querySelector(".cart-img"), p);
    box.appendChild(row);
  });

  const subtotalEl = document.getElementById("subtotal");
  if (subtotalEl) subtotalEl.textContent = money(subtotal);

  const guestHint = document.getElementById("guestHint");
  if (guestHint) guestHint.style.display = CURRENT_USER ? "none" : "block";

  await refreshBill();
}

function resetSummary() {
  const ids = ["s-subtotal","s-bulk","s-cat","s-cust","s-coupon","s-gst","s-final"];
  const defaults = ["₹0.00","-₹0.00","-₹0.00","-₹0.00","-₹0.00","₹0.00","₹0.00"];
  ids.forEach((id, i) => {
    const el = document.getElementById(id);
    if (el) el.textContent = defaults[i];
  });
}

async function refreshBill() {
  try {
    const res = await fetch(`${API}/cart/bill`);
    const bill = await res.json();
    if (bill.error) { resetSummary(); return; }
    if (bill.empty || bill.subtotal === undefined) { resetSummary(); return; }
    const set = (id, txt) => { const el = document.getElementById(id); if (el) el.textContent = txt; };
    set("s-subtotal", money(bill.subtotal));
    set("s-bulk",     "-" + money(bill.bulkDiscount));
    set("s-cat",      "-" + money(bill.categoryDiscount));
    set("s-cust",     "-" + money(bill.customerDiscount));
    set("s-coupon",   "-" + money(bill.couponDiscount));
    set("s-gst",      money(bill.gst));
    set("s-final",    money(bill.finalAmount));
    // Hide discount rows that don't apply, so the summary reads cleanly.
    [["s-bulk", bill.bulkDiscount], ["s-cat", bill.categoryDiscount],
     ["s-cust", bill.customerDiscount], ["s-coupon", bill.couponDiscount]].forEach(([id, v]) => {
      const row = document.getElementById(id)?.closest(".side-row");
      if (row) row.style.display = Number(v) > 0 ? "" : "none";
    });
    const saved = Number(bill.bulkDiscount) + Number(bill.categoryDiscount) +
                  Number(bill.customerDiscount) + Number(bill.couponDiscount);
    const banner = document.getElementById("savingsBanner");
    if (banner) {
      banner.classList.toggle("show", saved > 0);
      banner.innerHTML = `${ic("sparkles", 18)} You're saving ${money(saved)} on this order`;
    }
  } catch (e) { resetSummary(); }
}

async function updateQty(productId, qty) {
  const res = await fetch(`${API}/cart/update`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ productId, quantity: qty })
  });
  const data = await readJson(res);
  if (data.error) return showToast(data.error, true);
  await refreshCart();
}

async function removeItem(productId) {
  const res = await fetch(`${API}/cart/remove?productId=${encodeURIComponent(productId)}`, { method: "DELETE" });
  const data = await readJson(res);
  if (data.error) showToast(data.error, true);
  await refreshCart();
}

/* ========================================================================
   COUPON
   ======================================================================== */
async function applyCoupon() {
  const input = document.getElementById("couponInput");
  const code = input.value.trim().toUpperCase();
  if (!code) return;
  if (!/^[A-Z0-9]+$/.test(code)) {
    showToast("Coupon code must contain only A–Z and 0–9 (no spaces or symbols)", true);
    input.value = "";
    return;
  }
  input.value = code;
  const data = await postJson(`${API}/coupon`, { code });
  if (data.error) {
    input.value = "";
    showToast(data.error, true);
    await refreshBill();
    return;
  }
  showToast("Coupon applied ✓");
  await refreshBill();
}

function useCoupon(code) {
  const input = document.getElementById("couponInput");
  if (!input) return;
  input.value = code;
  applyCoupon();
}

function initCouponInputRestriction() {
  const input = document.getElementById("couponInput");
  if (!input) return;
  input.setAttribute("maxlength", "20");
  input.setAttribute("autocapitalize", "characters");
  input.setAttribute("autocomplete", "off");
  input.setAttribute("spellcheck", "false");
  input.addEventListener("input", (e) => {
    const cleaned = e.target.value.toUpperCase().replace(/[^A-Z0-9]/g, "");
    if (e.target.value !== cleaned) e.target.value = cleaned;
  });
  input.addEventListener("paste", (e) => {
    e.preventDefault();
    const pasted = (e.clipboardData || window.clipboardData).getData("text");
    const cleaned = pasted.toUpperCase().replace(/[^A-Z0-9]/g, "");
    document.execCommand("insertText", false, cleaned);
  });
}

async function checkout() {
  if (!await requireLogin()) return;
  window.location.href = "checkout.html";
}

/* ========================================================================
   PAGE: CHECKOUT
   ======================================================================== */
async function loadCheckout() {
  if (!await requireLogin()) return;
  const res = await fetch(`${API}/cart`);
  const cart = await res.json();
  const items = cart.items || [];

  if (items.length === 0) {
    showToast("Your cart is empty", true);
    setTimeout(() => window.location.href = "index.html", 1200);
    return;
  }

  const nameEl = document.getElementById("co-name");
  if (nameEl && CURRENT_USER) nameEl.value = CURRENT_USER.name;

  const box = document.getElementById("checkoutItems");
  if (box) {
    const eta = new Date(Date.now() + 24 * 60 * 60 * 1000);
    const etaText = eta.toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short" });
    box.innerHTML = items.map(it => `
      <div class="co-amz-item">
        <div class="co-amz-thumb">
          <img src="${productImage(it.product)}" alt="${escapeHtml(it.product.name)}"
               class="co-amz-img"
               onerror="this.onerror=null;this.src='${productPlaceholder(it.product)}'">
          <span class="q">${it.quantity}</span>
        </div>
        <div class="co-amz-info">
          <div class="co-amz-name">${escapeHtml(it.product.name)}</div>
          <div class="co-amz-meta">${money(it.product.price)} each · Arrives ${etaText}</div>
        </div>
        <div class="co-amz-price">${money(it.product.price * it.quantity)}</div>
      </div>
    `).join("");
    const subEl = document.getElementById("coItemsSub");
    if (subEl) {
      const totalQty = items.reduce((s, it) => s + it.quantity, 0);
      subEl.textContent = `${totalQty} item${totalQty !== 1 ? "s" : ""}`;
    }
  }

  const custTypeEl = document.getElementById("custType");
  if (custTypeEl) custTypeEl.textContent = cart.customerType || "REGULAR";

  const wireDeliverTo = () => {
    const name = document.getElementById("co-name")?.value.trim() || CURRENT_USER?.name || "Customer";
    const addr = document.getElementById("co-address")?.value.trim();
    const city = document.getElementById("co-city")?.value.trim();
    const state = document.getElementById("co-state")?.value.trim();
    const pin = document.getElementById("co-pincode")?.value.trim();

    const nameEl = document.getElementById("coDeliverName");
    const addrEl = document.getElementById("coDeliverAddr");
    const etaEl  = document.getElementById("coDeliverEta");

    if (nameEl) nameEl.textContent = name;
    const parts = [addr, city, state, pin].filter(Boolean);
    if (addrEl) addrEl.innerHTML = parts.length ? parts.join(", ") : "Add your delivery address";
    if (etaEl) {
      const eta = new Date(Date.now() + 24 * 60 * 60 * 1000);
      const etaText = eta.toLocaleDateString("en-IN", { weekday: "long", day: "numeric", month: "long" });
      etaEl.innerHTML = `${ic("truck", 16)} Arrives <b>${etaText}</b>`;
    }
  };

  ["co-name", "co-address", "co-city", "co-state", "co-pincode"].forEach(id => {
    const el = document.getElementById(id);
    if (el) {
      el.removeEventListener("input", wireDeliverTo);
      el.addEventListener("input", wireDeliverTo);
    }
  });
  wireDeliverTo();

  const phone = document.getElementById("co-phone");
  if (phone) {
    phone.setAttribute("maxlength", "10");
    phone.setAttribute("inputmode", "numeric");
    phone.addEventListener("input", (e) => {
      const cleaned = e.target.value.replace(/\D/g, "").slice(0, 10);
      if (e.target.value !== cleaned) e.target.value = cleaned;
    });
  }

  const pin = document.getElementById("co-pincode");
  if (pin) {
    pin.setAttribute("maxlength", "6");
    pin.setAttribute("inputmode", "numeric");
    pin.addEventListener("input", (e) => {
      const cleaned = e.target.value.replace(/\D/g, "").slice(0, 6);
      if (e.target.value !== cleaned) e.target.value = cleaned;
    });
  }

  await refreshBill();
}

async function placeOrder(e) {
  if (e) e.preventDefault();
  const addressLine = document.getElementById("co-address").value.trim();
  const city        = document.getElementById("co-city").value.trim();
  const state       = document.getElementById("co-state").value.trim();
  const pincode     = document.getElementById("co-pincode").value.trim();
  const phone       = document.getElementById("co-phone").value.trim();

  if (!addressLine || !city || !state || !pincode || !phone) {
    showToast("Please fill all address fields", true);
    return false;
  }
  if (phone.length !== 10) { showToast("Phone number must be exactly 10 digits", true); return false; }
  if (pincode.length !== 6) { showToast("PIN code must be exactly 6 digits", true); return false; }

  const btn = document.querySelector(".co-place-btn");
  if (btn) { btn.disabled = true; btn.innerHTML = "Placing your order…"; }
  const data = await postJson(`${API}/checkout`, { addressLine, city, state, pincode, phone });
  if (!data.success) {
    showToast(data.error || "Checkout failed", true);
    if (btn) { btn.disabled = false; btn.innerHTML = `${ic("lock", 17)} Place order`; }
    return false;
  }
  showOrderSuccess(data);
  loadCartCount();
  return false;
}

function showOrderSuccess(data) {
  const eta = new Date(Date.now() + 24 * 60 * 60 * 1000)
    .toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short" });
  const modal = document.createElement("div");
  modal.className = "modal-overlay show";
  modal.innerHTML = `
    <div class="modal-box success-box">
      <div class="success-check">
        <svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="#0b0b0f" stroke-width="2.6"
             stroke-linecap="round" stroke-linejoin="round"><path d="M20 6 9 17l-5-5"/></svg>
      </div>
      <h3 class="modal-title" style="font-size:26px">Order confirmed</h3>
      <p class="modal-message" style="margin-bottom:0">Thanks${CURRENT_USER ? ", " + escapeHtml(CURRENT_USER.name.split(" ")[0]) : ""}! We've received your order and will ship it soon.</p>
      <div class="success-meta">
        <div><small>Order number</small><b>#${data.orderId}</b></div>
        <div><small>Amount paid</small><b>${money(data.bill?.finalAmount)}</b></div>
        <div><small>Payment</small><b>Pay on delivery</b></div>
        <div><small>Arriving</small><b>${eta}</b></div>
      </div>
      <div class="modal-actions">
        <a class="btn btn-ghost" style="flex:1" href="index.html">Keep shopping</a>
        <a class="btn btn-dark" style="flex:1" href="profile.html">Track order</a>
      </div>
    </div>`;
  document.body.appendChild(modal);
}

/* ========================================================================
   PAGE: PROFILE
   ======================================================================== */
async function loadProfile() {
  if (!await requireLogin()) return;

  document.getElementById("avatar").textContent = initials(CURRENT_USER.name);
  document.getElementById("profileName").textContent = CURRENT_USER.name;
  document.getElementById("profileEmail").textContent = CURRENT_USER.email;

  const tierBadge = document.getElementById("profileTier");
  if (tierBadge) {
    tierBadge.textContent = CURRENT_USER.customerType;
    tierBadge.className = "profile-tier-badge " + tierClass(CURRENT_USER.customerType);
  }

  const sidebarAvatar = document.getElementById("sidebarAvatar");
  const sidebarName = document.getElementById("sidebarName");
  if (sidebarAvatar) sidebarAvatar.textContent = initials(CURRENT_USER.name);
  if (sidebarName) sidebarName.textContent = CURRENT_USER.name.split(" ")[0];

  const infoName = document.getElementById("infoName");
  const infoEmail = document.getElementById("infoEmail");
  const infoTier = document.getElementById("infoTier");
  const infoId = document.getElementById("infoId");
  if (infoName) infoName.textContent = CURRENT_USER.name;
  if (infoEmail) infoEmail.textContent = CURRENT_USER.email;
  if (infoTier) infoTier.textContent = CURRENT_USER.customerType;
  if (infoId) infoId.textContent = "#" + CURRENT_USER.id;

  const openFromHash = () => {
    const key = (location.hash || "").replace("#", "");
    const map = { membership: "panel-membership", coupons: "panel-coupons", account: "panel-account", orders: "panel-orders" };
    if (map[key]) switchAccountPanel(map[key], document.querySelector(`.account-nav [data-panel="${map[key]}"]`));
  };
  openFromHash();
  window.addEventListener("hashchange", openFromHash);

  await renderMembershipSection();
  await loadMyReviews();
  await loadMyOrders();
  startOrderStream();
}

/* Live order tracking: the server pushes "order-status" over Server-Sent Events
   the moment an admin moves an order (Packed → Shipped → …). EventSource
   reconnects by itself if the connection drops. */
let ORDER_STREAM = null;
function startOrderStream() {
  if (ORDER_STREAM || !("EventSource" in window)) return;
  ORDER_STREAM = new EventSource(`${API}/user/orders/stream`);
  ORDER_STREAM.addEventListener("order-status", async ev => {
    let d = {};
    try { d = JSON.parse(ev.data); } catch (_) {}
    showToast(`Order #${d.orderId}: ${d.label || d.status}`);
    const open = [...document.querySelectorAll(".order-side-body.open")].map(el => el.id);
    await loadMyOrders();
    open.forEach(id => {
      const body = document.getElementById(id);
      const btn = body?.closest(".amz-order")?.querySelector(".amz-details-btn");
      if (body && btn) toggleOrderSideBody(id.replace("order-side-body-", ""), btn);
    });
    const card = document.getElementById(`order-card-${d.orderId}`);
    if (card) { card.classList.add("just-updated"); setTimeout(() => card.classList.remove("just-updated"), 2400); }
  });
  ORDER_STREAM.addEventListener("order-placed", () => loadMyOrders());
  ORDER_STREAM.onerror = () => {
    // Signed out or session expired: stop instead of retrying forever.
    if (ORDER_STREAM && ORDER_STREAM.readyState === EventSource.CLOSED) ORDER_STREAM = null;
  };
  window.addEventListener("pagehide", () => { ORDER_STREAM?.close(); ORDER_STREAM = null; });
}

function copyCoupon(code, btn) {
  const done = () => { if (btn) { btn.textContent = "Copied"; setTimeout(() => btn.textContent = "Copy", 1500); } };
  if (navigator.clipboard) navigator.clipboard.writeText(code).then(done, done); else done();
  showToast(`${code} copied — apply it in your bag`);
}

function switchAccountPanel(panelId, element) {
  document.querySelectorAll(".account-panel").forEach(p => p.classList.remove("active"));
  const panel = document.getElementById(panelId);
  if (panel) panel.classList.add("active");
  document.querySelectorAll(".account-nav .nav-item").forEach(n => n.classList.remove("active"));
  if (element) element.classList.add("active");
}

/* ========================================================================
   MEMBERSHIP — 3 cards only, no big CURRENT PLAN panel
   ======================================================================== */
async function renderMembershipSection() {
  const container = document.getElementById("memberGrid");
  if (!container) return;
  container.innerHTML = `<div class="orders-loading">Loading membership…</div>`;

  try {
    const res = await fetch(`${API}/user/membership`);
    const data = await res.json();
    MY_MEMBERSHIP = data.membership || { tier: CURRENT_USER.customerType, autoRenew: true };
    MY_BILLING_HISTORY = data.history || [];
  } catch (e) {
    MY_MEMBERSHIP = { tier: CURRENT_USER.customerType, autoRenew: true };
    MY_BILLING_HISTORY = [];
  }

  renderMembershipUI();
}

function renderMembershipUI() {
  const container = document.getElementById("memberGrid");
  if (!container) return;

  const currentTier = (MY_MEMBERSHIP.tier || CURRENT_USER.customerType || "REGULAR").toUpperCase();
  const renewsAt = MY_MEMBERSHIP.renewsAt ? new Date(MY_MEMBERSHIP.renewsAt) : null;
  const autoRenew = !!MY_MEMBERSHIP.autoRenew;

  const daysLeft = renewsAt
    ? Math.max(0, Math.ceil((renewsAt - Date.now()) / (1000 * 60 * 60 * 24)))
    : null;

  const fmtDate = d => d.toLocaleDateString("en-IN", { day: "numeric", month: "long", year: "numeric" });

  const tiers = [
    { name: "REGULAR", rate: "0%",  desc: "Standard pricing for everyone",
      features: ["No discount", "Standard support", "Access to all products"] },
    { name: "PREMIUM", rate: "5%",  desc: "Save 5% on every order",
      features: ["5% off all orders", "Priority support", "Exclusive deals"] },
    { name: "VIP",     rate: "10%", desc: "Best savings tier", vip: true,
      features: ["10% off all orders", "Access to VIP20 coupon", "Free priority support", "Early access to new products"] }
  ];

  const plansHTML = tiers.map(t => {
    const isCurrent = currentTier === t.name;

    let btnLabel, btnDisabled, btnAction;
    if (isCurrent) {
      btnLabel = "Current Plan";
      btnDisabled = "disabled";
      btnAction = "";
    } else if (t.name === "REGULAR") {
      btnLabel = "Switch to REGULAR";
      btnDisabled = "";
      btnAction = `onclick="downgradeToRegular()"`;
    } else {
      const price = TIER_PRICING[t.name]?.amount || 0;
      btnLabel = `Upgrade · ₹${price}`;
      btnDisabled = "";
      btnAction = `onclick="upgradeTier('${t.name}')"`;
    }

    // Renewal info block — only on the current paid tier
    const renewalInfo = (isCurrent && renewsAt)
      ? `<div class="member-renewal">
           <div class="member-renewal-row">
             <span>Next renewal</span>
             <b>${fmtDate(renewsAt)}</b>
           </div>
           <div class="member-renewal-row">
             <span>Renews in</span>
             <b>${daysLeft} day${daysLeft !== 1 ? "s" : ""}</b>
           </div>
         </div>`
      : "";

    return `
      <div class="member-card ${t.vip ? 'vip-card' : ''} ${isCurrent ? 'current' : ''}">
        <div class="member-name">${t.name}</div>
        <div class="member-rate">${t.rate}</div>
        <div class="member-desc">${t.desc}</div>
        <ul class="member-features">
          ${t.features.map(f => `<li>${f}</li>`).join("")}
        </ul>
        ${renewalInfo}
        <button class="member-btn" ${btnDisabled} ${btnAction}>${btnLabel}</button>
      </div>`;
  }).join("");

  const historyHTML = MY_BILLING_HISTORY.length === 0
    ? `<div class="mem-history-empty">
         <p>No billing history yet. Your payments will appear here.</p>
       </div>`
    : `
      <div class="mem-history-table-wrap">
        <table class="mem-history-table">
          <thead>
            <tr>
              <th>Date</th>
              <th>Plan</th>
              <th>Amount</th>
              <th>Method</th>
              <th>Status</th>
              <th>Invoice</th>
            </tr>
          </thead>
          <tbody>
            ${MY_BILLING_HISTORY.map(p => {
              const d = p.paidAt ? new Date(p.paidAt) : null;
              const dateStr = d ? d.toLocaleDateString("en-IN", {
                day: "numeric", month: "short", year: "numeric"
              }) : "—";
              const methodLabel = {
                card: "Card", upi: "UPI", netbanking: "Net Banking"
              }[p.method] || p.method || "—";

              return `
                <tr>
                  <td>${dateStr}</td>
                  <td><span class="mem-tier-pill tier-${p.tier.toLowerCase()}">${p.tier}</span></td>
                  <td><b>${money(p.amount)}</b></td>
                  <td>${escapeHtml(methodLabel)}</td>
                  <td><span class="mem-status-pill status-${(p.status || 'paid').toLowerCase()}">${p.status || "PAID"}</span></td>
                  <td><code>${escapeHtml(p.invoiceNo || "—")}</code></td>
                </tr>`;
            }).join("")}
          </tbody>
        </table>
      </div>`;

    container.innerHTML = `
      <div class="member-grid member-grid-3">${plansHTML}</div>
      <div class="section-subtitle">Billing history</div>
      ${historyHTML}
    `;
}

/* ========================================================================
   MEMBERSHIP UPGRADE — payment modal
   ======================================================================== */
function upgradeTier(tier) {
  if (!CURRENT_USER) { showToast("Please login to upgrade", true); return; }
  if (CURRENT_USER.customerType === tier) { showToast("You are already on this tier"); return; }
  if (tier === "REGULAR") { showToast("You cannot downgrade to REGULAR here"); return; }

  const pricing = TIER_PRICING[tier];
  if (!pricing) return showToast("Unknown tier", true);
  openPaymentModal(tier, pricing);
}

function openPaymentModal(tier, pricing) {
  const old = document.getElementById("paymentModal");
  if (old) old.remove();

  const modal = document.createElement("div");
  modal.id = "paymentModal";
  modal.className = "modal-overlay show";
  modal.innerHTML = `
    <div class="modal-box payment-modal">
      <div class="payment-modal-head">
        <button class="payment-close" id="paymentClose" title="Close">✕</button>
        <div class="payment-badge">${tier}</div>
        <h3 class="modal-title" style="text-align:left;">Upgrade to ${tier}</h3>
        <p class="payment-sub">Unlock all the perks of ${tier} tier</p>
        <div class="payment-amount">${pricing.label}</div>
      </div>

      <div class="payment-methods">
        <label class="payment-method selected" data-method="card">
          <input type="radio" name="payMethod" value="card" checked>
          <span class="pay-icon">${ic("card", 20)}</span>
          <div class="pay-info">
            <div class="pay-name">Credit / Debit Card</div>
            <div class="pay-desc">Visa, Mastercard, RuPay</div>
          </div>
        </label>
        <label class="payment-method" data-method="upi">
          <input type="radio" name="payMethod" value="upi">
          <span class="pay-icon">${ic("phone", 20)}</span>
          <div class="pay-info">
            <div class="pay-name">UPI</div>
            <div class="pay-desc">GPay, PhonePe, Paytm</div>
          </div>
        </label>
        <label class="payment-method" data-method="netbanking">
          <input type="radio" name="payMethod" value="netbanking">
          <span class="pay-icon">${ic("home", 20)}</span>
          <div class="pay-info">
            <div class="pay-name">Net Banking</div>
            <div class="pay-desc">All major banks supported</div>
          </div>
        </label>
      </div>

      <div class="payment-form" id="cardForm">
        <label>Card number</label>
        <input type="text" id="pm-card" placeholder="1234 5678 9012 3456"
               inputmode="numeric" maxlength="19" autocomplete="cc-number">
        <div class="payment-form-row">
          <div>
            <label>Expiry</label>
            <input type="text" id="pm-expiry" placeholder="MM / YY"
                   inputmode="numeric" maxlength="7" autocomplete="cc-exp">
          </div>
          <div>
            <label>CVV</label>
            <input type="text" id="pm-cvv" placeholder="123"
                   inputmode="numeric" maxlength="4" autocomplete="cc-csc">
          </div>
        </div>
        <label>Name on card</label>
        <input type="text" id="pm-name" placeholder="John Doe" autocomplete="cc-name">
      </div>

      <div class="payment-form" id="upiForm" style="display:none;">
        <label>UPI ID</label>
        <input type="text" id="pm-upi" placeholder="yourname@upi" autocomplete="off">
      </div>

      <div class="payment-form" id="netbankingForm" style="display:none;">
        <label>Select your bank</label>
        <select id="pm-bank">
          <option value="">Choose a bank…</option>
          <option value="hdfc">HDFC Bank</option>
          <option value="icici">ICICI Bank</option>
          <option value="sbi">State Bank of India</option>
          <option value="axis">Axis Bank</option>
          <option value="kotak">Kotak Mahindra</option>
        </select>
      </div>

      <div class="payment-summary">
        <div class="payment-summary-row">
          <span>Amount</span>
          <span><b>${pricing.label}</b></span>
        </div>
      </div>

      <div class="modal-actions">
        <button class="modal-btn cancel" id="payCancel">Cancel</button>
        <button class="modal-btn admin-confirm" id="paySubmit">
          Pay ${pricing.label.split(" ")[0]} & Upgrade
        </button>
      </div>

      <div class="payment-secure">${ic("lock", 13)} Demo checkout: no real money is charged</div>
    </div>`;

  document.body.appendChild(modal);

  const close = () => modal.remove();
  modal.querySelector("#paymentClose").addEventListener("click", close);
  modal.querySelector("#payCancel").addEventListener("click", close);
  modal.addEventListener("click", (e) => { if (e.target === modal) close(); });

  let selectedMethod = "card";
  const methodLabels = modal.querySelectorAll(".payment-method");
  const forms = {
    card:        modal.querySelector("#cardForm"),
    upi:         modal.querySelector("#upiForm"),
    netbanking:  modal.querySelector("#netbankingForm")
  };

  methodLabels.forEach(label => {
    label.addEventListener("click", () => {
      selectedMethod = label.dataset.method;
      methodLabels.forEach(l => l.classList.toggle("selected", l === label));
      Object.keys(forms).forEach(k => {
        forms[k].style.display = k === selectedMethod ? "" : "none";
      });
    });
  });

  const cardEl = modal.querySelector("#pm-card");
  cardEl.addEventListener("input", (e) => {
    let v = e.target.value.replace(/\D/g, "").slice(0, 16);
    v = v.replace(/(.{4})/g, "$1 ").trim();
    e.target.value = v;
  });
  const expiryEl = modal.querySelector("#pm-expiry");
  expiryEl.addEventListener("input", (e) => {
    let v = e.target.value.replace(/\D/g, "").slice(0, 4);
    if (v.length >= 3) v = v.slice(0, 2) + " / " + v.slice(2);
    e.target.value = v;
  });
  const cvvEl = modal.querySelector("#pm-cvv");
  cvvEl.addEventListener("input", (e) => {
    e.target.value = e.target.value.replace(/\D/g, "").slice(0, 4);
  });

  modal.querySelector("#paySubmit").addEventListener("click", async () => {
    const payBtn = modal.querySelector("#paySubmit");

    if (selectedMethod === "card") {
      const num = cardEl.value.replace(/\s/g, "");
      const exp = expiryEl.value.replace(/\s/g, "");
      const cvv = cvvEl.value;
      if (num.length < 16) return showToast("Enter a valid 16-digit card number", true);
      if (exp.length < 5)  return showToast("Enter a valid expiry (MM / YY)", true);
      if (cvv.length < 3)  return showToast("Enter a valid CVV", true);
    }
    if (selectedMethod === "upi") {
      const upi = modal.querySelector("#pm-upi").value.trim();
      if (!upi.includes("@")) return showToast("Enter a valid UPI ID", true);
    }
    if (selectedMethod === "netbanking") {
      const bank = modal.querySelector("#pm-bank").value;
      if (!bank) return showToast("Please select your bank", true);
    }

    payBtn.disabled = true;
    payBtn.textContent = "Processing payment…";

    await new Promise(r => setTimeout(r, 1200));

    try {
      const data = await postJson(`${API}/user/upgrade/paid`, {
        customerType: tier,
        paymentMethod: selectedMethod,
        amount: pricing.amount
      });

      if (data.error) {
        showToast(data.error, true);
        payBtn.disabled = false;
        payBtn.textContent = `Pay ${pricing.label.split(" ")[0]} & Upgrade`;
        return;
      }

      close();
      showToast(`Payment successful! Welcome to ${tier} ✓`);
      CURRENT_USER = data.user;
      USER_LOAD_PROMISE = null;

      await renderMembershipSection();
      loadUserHeader();

    } catch (err) {
      showToast("Payment failed. Please try again.", true);
      payBtn.disabled = false;
      payBtn.textContent = `Pay ${pricing.label.split(" ")[0]} & Upgrade`;
    }
  });
}

/* ========================================================================
   CANCEL / DOWNGRADE
   ======================================================================== */
function confirmCancelMembership() {
  const old = document.getElementById("cancelMembershipModal");
  if (old) old.remove();

  const modal = document.createElement("div");
  modal.id = "cancelMembershipModal";
  modal.className = "modal-overlay show";
  modal.innerHTML = `
    <div class="modal-box cancel-modal">
      <div class="modal-icon warn-icon">⚠</div>
      <h3 class="modal-title">Cancel membership?</h3>
      <p class="modal-message">
        You'll lose your ${(MY_MEMBERSHIP?.tier || "").toUpperCase()} benefits immediately and switch back to REGULAR pricing.
      </p>
      <div class="cancel-reason-wrap">
        <label class="cancel-reason-label">Reason (optional)</label>
        <select id="cancelMemReason" class="cancel-reason-select">
          <option value="">Select a reason…</option>
          <option value="Too expensive">Too expensive</option>
          <option value="Not using it enough">Not using it enough</option>
          <option value="Found a better option">Found a better option</option>
          <option value="Just testing">Just testing</option>
          <option value="Other">Other</option>
        </select>
      </div>
      <div class="modal-actions">
        <button class="modal-btn cancel" id="memKeep">Keep membership</button>
        <button class="modal-btn confirm" id="memConfirm">Yes, cancel</button>
      </div>
    </div>`;

  document.body.appendChild(modal);

  const cleanup = (result) => { modal.remove(); if (result !== null) doCancelMembership(result); };
  modal.querySelector("#memKeep").addEventListener("click", () => cleanup(null));
  modal.querySelector("#memConfirm").addEventListener("click", () => {
    const reason = modal.querySelector("#cancelMemReason").value || "Not specified";
    cleanup(reason);
  });
  modal.addEventListener("click", (e) => { if (e.target === modal) cleanup(null); });
}

async function doCancelMembership(reason) {
  try {
    const data = await postJson(`${API}/user/membership/cancel`, { reason });
    if (data.error) { showToast(data.error, true); return; }

    showToast("Membership cancelled. You are back on REGULAR.");
    CURRENT_USER = data.user;
    USER_LOAD_PROMISE = null;

    await renderMembershipSection();
    loadUserHeader();
  } catch (e) {
    showToast("Failed to cancel. Try again.", true);
  }
}

async function downgradeToRegular() {
  if (!confirm("Switch to REGULAR? You'll lose all premium benefits immediately.")) return;
  try {
    const data = await postJson(`${API}/user/upgrade`, { customerType: "REGULAR" });
    if (data.error) { showToast(data.error, true); return; }
    showToast("Switched to REGULAR");
    CURRENT_USER = data.user;
    USER_LOAD_PROMISE = null;
    await renderMembershipSection();
    loadUserHeader();
  } catch (e) {
    showToast("Failed to switch. Try again.", true);
  }
}

/* ========================================================================
   REVIEWS — DATA
   ======================================================================== */
async function loadMyReviews() {
  try {
    const res = await fetch(`${API}/user/reviews/my`);
    const data = await res.json();
    MY_REVIEWS = Array.isArray(data) ? data : [];
  } catch (e) { MY_REVIEWS = []; }
}
function hasReviewed(productId) {
  const pid = String(productId);
  return MY_REVIEWS.some(r => String(r.productId) === pid);
}
async function loadProductRating(productId, force = false) {
  const pid = String(productId);
  if (!force && PRODUCT_RATINGS[pid]) return PRODUCT_RATINGS[pid];
  try {
    const res = await fetch(`${API}/products/${pid}/rating`);
    if (!res.ok) throw new Error("HTTP " + res.status);
    const data = await res.json();
    const safe = { average: Number(data.average) || 0, count: Number(data.count) || 0 };
    PRODUCT_RATINGS[pid] = safe;
    return safe;
  } catch (e) { return { average: 0, count: 0 }; }
}
async function hydrateRatingEl(el, productId, size = 14) {
  if (!el) return;
  const r = await loadProductRating(productId);
  const target = document.getElementById(el.id);
  if (!target) return;
  if (r.count === 0) {
    target.innerHTML = `${renderStars(0, size)} <span class="card-rating-count">No reviews</span>`;
  } else {
    target.innerHTML = `${renderStars(r.average, size)} ` +
                       `<span class="card-rating-count">${r.average.toFixed(1)} (${r.count})</span>`;
  }
}

/* ========================================================================
   REVIEWS — SUBMIT MODAL
   ======================================================================== */
function openReviewModal(orderId, productId, productName) {
  const old = document.getElementById("reviewModal");
  if (old) old.remove();
  const modal = document.createElement("div");
  modal.id = "reviewModal";
  modal.className = "modal-overlay show";
  modal.innerHTML = `
    <div class="modal-box review-modal">
      <h3 class="modal-title">Rate & review</h3>
      <div class="review-product-name">${escapeHtml(productName)}</div>
      <div class="review-stars" id="reviewStars">
        ${[1,2,3,4,5].map(n => `<button type="button" class="star" data-value="${n}">★</button>`).join("")}
      </div>
      <div class="review-rating-label" id="reviewRatingLabel">Tap a star to rate</div>
      <textarea id="reviewFeedback" class="review-feedback"
                placeholder="Share your experience (optional)"
                maxlength="500" rows="4"></textarea>
      <div class="modal-actions review-actions">
        <button class="modal-btn cancel" id="reviewCancel">Cancel</button>
        <button class="modal-btn view-all" id="reviewViewAll">View all reviews</button>
        <button class="modal-btn confirm" id="reviewSubmit" disabled>Submit</button>
      </div>
    </div>`;
  document.body.appendChild(modal);

  let selectedRating = 0;
  const starsWrap = modal.querySelector("#reviewStars");
  const ratingLabel = modal.querySelector("#reviewRatingLabel");
  const submitBtn = modal.querySelector("#reviewSubmit");
  const feedbackEl = modal.querySelector("#reviewFeedback");
  const labels = ["", "Very poor", "Poor", "Average", "Good", "Excellent"];

  starsWrap.querySelectorAll(".star").forEach(btn => {
    btn.addEventListener("click", () => {
      selectedRating = parseInt(btn.dataset.value, 10);
      starsWrap.querySelectorAll(".star").forEach(s => {
        s.classList.toggle("active", parseInt(s.dataset.value, 10) <= selectedRating);
      });
      ratingLabel.textContent = `${selectedRating} / 5 · ${labels[selectedRating]}`;
      submitBtn.disabled = false;
    });
    btn.addEventListener("mouseenter", () => {
      const v = parseInt(btn.dataset.value, 10);
      starsWrap.querySelectorAll(".star").forEach(s => {
        s.classList.toggle("hover", parseInt(s.dataset.value, 10) <= v);
      });
    });
  });
  starsWrap.addEventListener("mouseleave", () => {
    starsWrap.querySelectorAll(".star").forEach(s => s.classList.remove("hover"));
  });

  const cleanup = () => modal.remove();
  modal.querySelector("#reviewCancel").addEventListener("click", cleanup);
  modal.addEventListener("click", (e) => { if (e.target === modal) cleanup(); });

  modal.querySelector("#reviewViewAll").addEventListener("click", () => {
    cleanup();
    showReviewsForProduct(productId, productName);
  });

  submitBtn.addEventListener("click", async () => {
    if (selectedRating < 1) return;
    submitBtn.disabled = true;
    submitBtn.textContent = "Submitting…";
    try {
      const data = await postJson(`${API}/user/reviews/submit`, {
        orderId, productId, rating: selectedRating,
        feedback: feedbackEl.value.trim()
      });
      if (data.error) {
        showToast(data.error, true);
        submitBtn.disabled = false;
        submitBtn.textContent = "Submit";
        return;
      }
      showToast("Thanks for your review ✓");
      cleanup();
      delete PRODUCT_RATINGS[String(productId)];
      await loadMyReviews();
      await loadMyOrders();
      const el = document.getElementById(`rating-${productId}`);
      if (el) hydrateRatingEl(el, productId, 14);
    } catch (err) {
      showToast("Failed to submit review", true);
      submitBtn.disabled = false;
      submitBtn.textContent = "Submit";
    }
  });
}

/* ========================================================================
   REVIEWS — VIEW ALL MODAL
   ======================================================================== */
async function showReviewsForProduct(productId, productName) {
  const old = document.getElementById("reviewsViewModal");
  if (old) old.remove();

  const modal = document.createElement("div");
  modal.id = "reviewsViewModal";
  modal.className = "modal-overlay show";
  modal.innerHTML = `
    <div class="modal-box reviews-view-modal">
      <div class="reviews-view-head">
        <h3 class="modal-title">Customer reviews</h3>
        <button class="reviews-close" id="reviewsClose">✕</button>
      </div>
      <div class="review-product-name">${escapeHtml(productName)}</div>
      <div id="reviewsList"></div>
    </div>`;
  document.body.appendChild(modal);

  const listEl = modal.querySelector("#reviewsList");
  const cleanup = () => modal.remove();
  modal.querySelector("#reviewsClose").addEventListener("click", cleanup);
  modal.addEventListener("click", (e) => { if (e.target === modal) cleanup(); });

  renderSkeletonReviews(listEl, 3);

  try {
    const res = await fetch(`${API}/products/${productId}/reviews`);
    const reviews = await res.json();

    if (!Array.isArray(reviews) || reviews.length === 0) {
      listEl.innerHTML = `
        <div class="reviews-empty">
          <div style="font-size:40px">💬</div>
          <h4>No reviews yet</h4>
          <p>Be the first to review this product!</p>
        </div>`;
      return;
    }

    const avg = reviews.reduce((s, r) => s + r.rating, 0) / reviews.length;
    const roundedAvg = Math.round(avg * 10) / 10;

    listEl.innerHTML = `
      <div class="reviews-summary">
        <div class="reviews-avg">
          <div class="reviews-avg-num">${roundedAvg.toFixed(1)}</div>
          <div class="reviews-avg-stars">${renderStars(roundedAvg, 18)}</div>
          <div class="reviews-avg-count">${reviews.length} review${reviews.length !== 1 ? "s" : ""}</div>
        </div>
      </div>
      <div class="reviews-items">
        ${reviews.map(r => `
          <div class="review-item">
            <div class="review-item-head">
              <div class="review-avatar">${initials(r.userName || "?")}</div>
              <div>
                <div class="review-user">${escapeHtml(r.userName || "Anonymous")}</div>
                <div class="review-date">${(r.createdAt || "").substring(0, 16)}</div>
              </div>
            </div>
            <div class="review-stars-line">${renderStars(r.rating, 16)}</div>
            ${r.feedback ? `<div class="review-text">${escapeHtml(r.feedback)}</div>` : ""}
          </div>`).join("")}
      </div>`;
  } catch (e) {
    listEl.innerHTML = `<div class="reviews-empty"><h4>Error loading reviews</h4></div>`;
  }
}

/* ========================================================================
   PAGE: PROFILE — MY ORDERS
   ======================================================================== */
const ORDER_STEPS = [
  { key: "PLACED", label: "Order placed", short: "Ordered" },
  { key: "PACKED", label: "Packed", short: "Packed" },
  { key: "SHIPPED", label: "Shipped", short: "Shipped" },
  { key: "OUT_FOR_DELIVERY", label: "Out for delivery", short: "Out for delivery" },
  { key: "DELIVERED", label: "Delivered", short: "Delivered" }
];

/** Server sends "yyyy-MM-dd HH:mm:ss" in its local time; Safari needs the "T". */
function parseServerTime(s) {
  if (!s) return null;
  const d = new Date(String(s).replace(" ", "T"));
  return isNaN(d.getTime()) ? null : d;
}

function timeAgo(d) {
  if (!d) return "";
  const secs = Math.max(0, Math.round((Date.now() - d.getTime()) / 1000));
  if (secs < 60) return "just now";
  const mins = Math.round(secs / 60);
  if (mins < 60) return `${mins} min ago`;
  const hrs = Math.round(mins / 60);
  if (hrs < 24) return `${hrs} h ago`;
  const days = Math.round(hrs / 24);
  return days === 1 ? "yesterday" : `${days} days ago`;
}

async function loadMyOrders() {
  const container = document.getElementById("myOrdersList");
  if (!container) return;
  try {
    const res = await fetch(`${API}/user/orders`);
    const orders = await res.json();
    const setStat = (id, v) => { const el = document.getElementById(id); if (el) el.textContent = v; };
    if (Array.isArray(orders)) {
      const live = orders.filter(o => (o.status || "").toUpperCase() !== "CANCELLED");
      setStat("statOrdersCount", orders.length);
      setStat("statSpent", money(Math.round(live.reduce((s, o) => s + Number(o.finalAmount || 0), 0))));
      setStat("statSaved", money(Math.round(live.reduce((s, o) => s + Number(o.totalDiscount || 0), 0))));
    }
    if (!Array.isArray(orders) || orders.length === 0) {
      container.innerHTML = `
        <div class="orders-empty-side">
          <div class="empty-ic">${ic("package", 30)}</div>
          <h4>No orders yet</h4>
          <p>When you place an order, you can track it here.</p>
          <a href="index.html#shop" class="btn-shop">Start shopping</a>
        </div>`;
      return;
    }
    container.innerHTML = orders.map(o => renderOrderSideCard(o)).join("");
  } catch (e) {
    container.innerHTML = `<div class="orders-empty-side">Error: ${escapeHtml(e.message)}</div>`;
  }
}

/* ============================================================
   AMAZON-STYLE ORDER CARD
   ============================================================ */
function renderOrderSideCard(o) {
  const items = o.items || [];
  const totalItems = items.reduce((s, it) => s + it.quantity, 0);

  const thumbs = items.slice(0, 4).map(it => `
    <div class="amz-thumb">
      <img src="images/${it.productId}.jpg" alt="${escapeHtml(it.productName || it.productId)}"
           onerror="this.onerror=null;this.style.display='none'">
    </div>`).join("");

  const moreCount = items.length > 4 ? `<div class="amz-more">+${items.length - 4}</div>` : "";
  const namesPreview = items.slice(0, 2).map(it => escapeHtml(it.productName || it.productId))
    .join(", ") + (items.length > 2 ? ` and ${items.length - 2} more` : "");

  const fmtDate = d => d.toLocaleDateString("en-IN", { day: "numeric", month: "long", year: "numeric" });
  const fmtDateTime = d => d.toLocaleString("en-IN", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
  const fmtShort = d => d.toLocaleString("en-IN", { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });

  const placedAt = parseServerTime(o.createdAt) || new Date();
  const status = (o.status || "PLACED").toUpperCase();
  const history = Array.isArray(o.history) ? o.history : [];
  const when = {};
  history.forEach(h => { when[h.status] = parseServerTime(h.changedAt); });
  const last = history.length ? history[history.length - 1] : null;
  const lastAt = last ? parseServerTime(last.changedAt) : placedAt;

  const stepIdx = ORDER_STEPS.findIndex(s => s.key === status);
  const progressStep = status === "CANCELLED" ? -1 : Math.max(0, stepIdx);
  const eta = new Date(placedAt.getTime() + 3 * 24 * 60 * 60 * 1000);

  let headline = o.statusLabel || ORDER_STEPS[progressStep]?.label || status;
  let subtext;
  if (status === "CANCELLED") {
    subtext = `Cancelled on ${fmtDateTime(when.CANCELLED || lastAt)}`;
  } else if (status === "DELIVERED") {
    subtext = `Delivered on ${fmtDateTime(when.DELIVERED || lastAt)}`;
  } else {
    subtext = `Expected by ${eta.toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short" })}`
            + ` · updated ${timeAgo(lastAt)}`;
  }

  const progressBar = status !== "CANCELLED"
    ? `
      <div class="amz-progress">
        ${ORDER_STEPS.map((s, i) => `
          <div class="amz-step ${i <= progressStep ? 'done' : ''} ${i === progressStep ? 'active' : ''}">
            <div class="amz-step-dot">${i <= progressStep ? "✓" : i + 1}</div>
            <div class="amz-step-label">${s.short}</div>
            <div class="amz-step-time">${when[s.key] ? fmtShort(when[s.key]) : "&nbsp;"}</div>
          </div>
          ${i < ORDER_STEPS.length - 1 ? `<div class="amz-step-line ${i < progressStep ? 'done' : ''}"></div>` : ""}
        `).join("")}
      </div>` : "";

  const pillClass = { CANCELLED: "cancelled", DELIVERED: "delivered", OUT_FOR_DELIVERY: "out-for-delivery",
                      SHIPPED: "shipped", PACKED: "packed" }[status] || "placed";
  const pillLabel = status === "PLACED" ? "Ordered" : (ORDER_STEPS[progressStep]?.label || "Cancelled");
  if (status === "CANCELLED") headline = "Order cancelled";

  const cancelReason = o.cancelReason
    ? `<div class="amz-cancel-reason">Reason: ${escapeHtml(o.cancelReason)}</div>` : "";

  const timeline = history.length ? `
    <h4>Tracking history</h4>
    <ol class="track-timeline">
      ${history.slice().reverse().map((h, i) => `
        <li class="${i === 0 ? 'latest' : ''} ${h.status === 'CANCELLED' ? 'cancelled' : ''}">
          <div class="tt-dot"></div>
          <div class="tt-body">
            <div class="tt-title">${escapeHtml(h.label || h.status)}</div>
            <div class="tt-time">${fmtDateTime(parseServerTime(h.changedAt) || placedAt)}</div>
            ${h.note ? `<div class="tt-note">${escapeHtml(h.note)}</div>` : ""}
          </div>
        </li>`).join("")}
    </ol>` : "";

  const dbStatus = status;
  return `
    <div class="amz-order ${status === 'CANCELLED' ? 'amz-cancelled' : ''}" id="order-card-${o.orderId}">
      <div class="amz-order-head">
        <div class="amz-col">
          <div class="amz-label">Order #${o.orderId}</div>
          <div class="amz-value">${fmtDate(placedAt)}</div>
        </div>
        <div class="amz-col">
          <div class="amz-label">Total</div>
          <div class="amz-value">${money(o.finalAmount)}</div>
        </div>
        <div class="amz-col amz-col-actions">
          <button class="amz-details-btn" onclick="toggleOrderSideBody(${o.orderId}, this)">
            <span>Order details</span>
            <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="3" stroke-linecap="round" stroke-linejoin="round">
              <polyline points="6 9 12 15 18 9"/>
            </svg>
          </button>
        </div>
      </div>

      <div class="amz-headline">
        <div class="amz-headline-main">
          <span class="amz-status-pill ${pillClass}">${pillLabel}</span>
          <span class="amz-headline-text">${escapeHtml(headline)}</span>
          ${o.orderSource === "FLASH_SALE" ? `<span class="amz-flash-tag">${ic("zap", 12)} Flash deal</span>` : ""}
        </div>
        <div class="amz-headline-sub">${subtext}</div>
      </div>

      ${progressBar}

      <div class="amz-order-body">
        <div class="amz-thumbs">${thumbs}${moreCount}</div>
        <div class="amz-info">
          <div class="amz-title">${namesPreview}</div>
          <div class="amz-meta">
            <span class="order-badge-side ${(o.customerType || 'regular').toLowerCase()}">${escapeHtml(o.customerType || "REGULAR")}</span>
            ${o.couponCode ? `<span class="amz-coupon">${escapeHtml(o.couponCode)}</span>` : ""}
            <span class="amz-dot">·</span>
            <span>${totalItems} item${totalItems !== 1 ? "s" : ""}</span>
          </div>
        </div>
        ${o.addressLine ? `
          <div class="amz-ship-to">
            <div class="amz-ship-to-label">Ship to</div>
            <div class="amz-ship-to-name">${escapeHtml(o.userName || (CURRENT_USER && CURRENT_USER.name) || "Customer")}</div>
            <div class="amz-ship-to-addr">
              ${escapeHtml(o.addressLine)}<br>
              ${escapeHtml(o.city || "")}, ${escapeHtml(o.state || "")} — ${escapeHtml(o.pincode || "")}
            </div>
            ${o.phone ? `<div class="amz-ship-to-phone">${escapeHtml(o.phone)}</div>` : ""}
          </div>` : ""}
      </div>

      <div class="amz-order-actions">
        ${o.cancellable
          ? `<div class="amz-cancel-wrap">
               <button class="amz-cancel-btn" onclick="cancelOrder(${o.orderId})">
                 <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                      stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">
                   <circle cx="12" cy="12" r="10"/>
                   <line x1="15" y1="9" x2="9" y2="15"/>
                   <line x1="9" y1="9" x2="15" y2="15"/>
                 </svg>
                 Cancel order
               </button>
               <div class="amz-cancel-hint">You can cancel until the order ships</div>
             </div>`
          : status === "CANCELLED"
            ? `<span class="amz-cancelled-note">
                 This order was cancelled${o.cancelReason ? ` · ${escapeHtml(o.cancelReason)}` : ""}
               </span>`
            : status === "DELIVERED"
              ? `<span class="amz-delivered-note">✓ Delivered — order complete</span>`
              : `<span class="amz-live-note"><i class="live-dot"></i> Live tracking · this page updates by itself</span>`
        }
      </div>

      <div class="order-side-body" id="order-side-body-${o.orderId}">
        <div class="amz-details">
          <h4>Items in this order</h4>
          ${items.map(it => {
            const reviewed = hasReviewed(it.productId);
            const showReviewBtn = (dbStatus === "DELIVERED") && !reviewed;
            const safeName = escapeHtml(it.productName || it.productId).replace(/'/g, "\\'");
            return `
              <div class="amz-line-item">
                <img src="images/${it.productId}.jpg" alt=""
                     onerror="this.onerror=null;this.style.display='none'">
                <div class="amz-line-info">
                  <div class="amz-line-name">${escapeHtml(it.productName || it.productId)}</div>
                  <div class="amz-line-meta">Qty ${it.quantity} · ${money(it.unitPrice)} each</div>
                </div>
                <div class="amz-line-price">${money(it.lineTotal)}</div>
                ${showReviewBtn ? `
                  <button class="amz-review-btn"
                          onclick="openReviewModal(${o.orderId}, '${it.productId}', '${safeName}')">
                    ★ Rate this product
                  </button>
                ` : reviewed ? `
                  <span class="amz-reviewed-note">✓ Reviewed</span>
                ` : ""}
              </div>`;
          }).join("")}
          ${timeline}
          <div class="amz-bill">
            <div class="row"><span>Subtotal</span><span>${money(o.subtotal)}</span></div>
            <div class="row"><span>Total discount</span><span class="green">−${money(o.totalDiscount)}</span></div>
            <div class="row"><span>GST</span><span>${money(o.gst)}</span></div>
            <div class="row total"><span>Grand Total</span><span>${money(o.finalAmount)}</span></div>
          </div>
          ${cancelReason}
        </div>
      </div>
    </div>`;
}

function toggleOrderSideBody(orderId, btn) {
  const body = document.getElementById(`order-side-body-${orderId}`);
  if (!body) return;
  const isOpen = body.classList.toggle("open");
  btn.classList.toggle("open", isOpen);
  const span = btn.querySelector("span");
  if (span) span.textContent = isOpen ? "Hide details" : "Order details";
}

/* ============================================================
   Cancel order flow
   ============================================================ */
async function cancelOrder(orderId) {
  const reason = await showCancelConfirm(orderId);
  if (!reason) return;
  try {
    const data = await postJson(`${API}/user/orders/cancel`, { orderId, reason });
    if (data.error) { showToast(data.error, true); return; }
    showToast("Order cancelled ✓");
    await loadMyOrders();
  } catch (e) { showToast("Failed to cancel order", true); }
}

function showCancelConfirm(orderId) {
  return new Promise(resolve => {
    const old = document.getElementById("cancelOrderModal");
    if (old) old.remove();
    const modal = document.createElement("div");
    modal.id = "cancelOrderModal";
    modal.className = "modal-overlay show";
    modal.innerHTML = `
      <div class="modal-box cancel-modal">
        <div class="modal-icon warn-icon">⚠</div>
        <h3 class="modal-title">Cancel order #${orderId}?</h3>
        <p class="modal-message">Tell us why you're cancelling. Your feedback helps us improve.</p>
        <div class="cancel-reason-wrap">
          <label class="cancel-reason-label">Reason for cancellation</label>
          <select id="cancelReasonSelect" class="cancel-reason-select">
            <option value="">Select a reason…</option>
            <option value="Changed my mind">Changed my mind</option>
            <option value="Ordered by mistake">Ordered by mistake</option>
            <option value="Found a better price elsewhere">Found a better price elsewhere</option>
            <option value="Delivery time too long">Delivery time too long</option>
            <option value="Item no longer needed">Item no longer needed</option>
            <option value="Other">Other (please specify)</option>
          </select>
          <textarea id="cancelReasonOther" class="cancel-reason-other"
                    placeholder="Tell us more…" rows="2" style="display:none;" maxlength="200"></textarea>
        </div>
        <div class="modal-actions">
          <button class="modal-btn cancel" id="cancelOrderNo">Keep order</button>
          <button class="modal-btn confirm" id="cancelOrderYes" disabled>Yes, cancel</button>
        </div>
      </div>`;
    document.body.appendChild(modal);
    const select   = modal.querySelector("#cancelReasonSelect");
    const otherBox = modal.querySelector("#cancelReasonOther");
    const yesBtn   = modal.querySelector("#cancelOrderYes");
    const noBtn    = modal.querySelector("#cancelOrderNo");
    select.addEventListener("change", () => {
      if (select.value === "Other") { otherBox.style.display = "block"; otherBox.focus(); }
      else { otherBox.style.display = "none"; otherBox.value = ""; }
      updateYesState();
    });
    otherBox.addEventListener("input", updateYesState);
    function updateYesState() {
      if (select.value === "Other") yesBtn.disabled = otherBox.value.trim().length < 3;
      else yesBtn.disabled = select.value === "";
    }
    const cleanup = (result) => { modal.remove(); resolve(result); };
    noBtn.addEventListener("click", () => cleanup(null));
    yesBtn.addEventListener("click", () => {
      const reason = select.value === "Other" ? otherBox.value.trim() : select.value;
      cleanup(reason || "Not specified");
    });
    modal.addEventListener("click", (e) => { if (e.target === modal) cleanup(null); });
  });
}

/* ========================================================================
   WISHLIST
   ======================================================================== */
async function loadMyWishlist() {
  try {
    const res = await fetch(`${API}/user/wishlist/ids`);
    const data = await res.json();
    MY_WISHLIST = Array.isArray(data) ? data : [];
  } catch (e) { MY_WISHLIST = []; }
  updateWishlistBadge(MY_WISHLIST.length);
}
function updateWishlistBadge(count) {
  const el = document.getElementById("wishCount");
  if (!el) return;
  if (count > 0) { el.textContent = count; el.style.display = "inline-block"; }
  else { el.style.display = "none"; }
}
async function toggleWishlist(productId, btnEl) {
  await ensureUserLoaded();
  if (!CURRENT_USER) {
    showToast("Please login to use wishlist", true);
    setTimeout(() => window.location.href = "login.html", 1200);
    return;
  }
  const inWish = MY_WISHLIST.includes(productId);
  const endpoint = inWish ? "remove" : "add";
  try {
    const res = await postJson(`${API}/user/wishlist/${endpoint}`, { productId });
    if (res.error) { showToast(res.error, true); return; }
    if (inWish) {
      MY_WISHLIST = MY_WISHLIST.filter(id => id !== productId);
      showToast("Removed from wishlist");
    } else {
      MY_WISHLIST.push(productId);
      showToast("Added to wishlist ♥");
    }
    document.querySelectorAll(`[data-product="${productId}"], #wishToggle`).forEach(el => {
      if (el.id === "wishToggle" && el !== btnEl) return;
      el.classList.toggle("active", !inWish);
    });
    if (btnEl) btnEl.classList.toggle("active", !inWish);
    updateWishlistBadge(MY_WISHLIST.length);
    if (PAGE === "wishlist") await renderWishlist();
  } catch (e) { showToast("Wishlist update failed", true); }
}
async function renderWishlist() {
  const grid = document.getElementById("wishlistGrid");
  const empty = document.getElementById("wishlistEmpty");
  const count = document.getElementById("wishlistCount");
  if (!grid) return;
  if (!await requireLogin()) return;
  renderSkeletonCards(grid, 4);
  try {
    const res = await fetch(`${API}/user/wishlist`);
    const items = await res.json();
    if (!Array.isArray(items) || items.length === 0) {
      grid.innerHTML = "";
      if (empty) empty.style.display = "block";
      if (count) count.textContent = "0 items";
      return;
    }
    if (empty) empty.style.display = "none";
    if (count) count.textContent = `${items.length} item${items.length !== 1 ? "s" : ""}`;
    ALL_PRODUCTS = items;
    grid.innerHTML = items.map((p, i) => productCardHTML(p, { index: i })).join("");
    items.forEach(p => hydrateRatingEl(document.getElementById(`rating-${p.productId}`), p.productId, 13));
  } catch (e) { if (empty) empty.style.display = "block"; }
}

/* ========================================================================
   LIVE SEARCH SUGGESTIONS
   ======================================================================== */
function initSearchSuggestions() {
  const input = document.getElementById("searchInput");
  if (!input) return;
  let wrap = input.closest(".search-input-wrap");
  if (!wrap) return;
  let drop = document.getElementById("searchSuggest");
  if (!drop) {
    drop = document.createElement("div");
    drop.id = "searchSuggest";
    drop.className = "search-suggest";
    wrap.appendChild(drop);
  }
  let debounceId = null;
  input.addEventListener("input", () => {
    clearTimeout(debounceId);
    const q = input.value.trim().toLowerCase();
    if (!q) { drop.classList.remove("show"); drop.innerHTML = ""; return; }
    debounceId = setTimeout(() => {
      const matches = ALL_PRODUCTS
        .filter(p =>
          p.name.toLowerCase().includes(q) ||
          p.category.toLowerCase().includes(q) ||
          p.productId.toLowerCase().includes(q))
        .slice(0, 6);
      if (matches.length === 0) {
        drop.innerHTML = `<div class="suggest-empty">No products match "${escapeHtml(input.value)}"</div>`;
        drop.classList.add("show");
        return;
      }
      drop.innerHTML = matches.map(p => `
        <div class="suggest-item" onmousedown="event.preventDefault(); location.href='product.html?id=${p.productId}'">
          <img src="images/${p.productId}.jpg" alt="" onerror="this.onerror=null;this.src='${productPlaceholder(p)}'">
          <div class="suggest-info">
            <div class="suggest-name">${escapeHtml(p.name)}</div>
            <div class="suggest-cat">${p.category}</div>
          </div>
          <div class="suggest-price">${money(p.price)}</div>
        </div>`).join("");
      drop.classList.add("show");
    }, 180);
  });
  input.addEventListener("keydown", e => {
    if (e.key === "Enter") { drop.classList.remove("show"); applyFilters(); }
    if (e.key === "Escape") drop.classList.remove("show");
  });
  document.addEventListener("click", e => {
    if (!wrap.contains(e.target)) drop.classList.remove("show");
  });
}


/* ========================================================================
   ADMIN PANEL
   ======================================================================== */
async function adminLogout() {
  if (!confirm("Logout from admin panel?")) return;
  await postJson(`${API}/user/logout`, {});
  CURRENT_USER = null;
  USER_LOAD_PROMISE = null;
  window.location.href = "login.html";
}

async function loadAdminDashboard() {
  const me = await fetch(`${API}/user/me`).then(r => r.json()).catch(() => ({}));
  if (!me.loggedIn || !me.isAdmin) { window.location.href = "login.html"; return; }
  const adminInfo = document.getElementById("adminInfo");
  if (adminInfo) adminInfo.textContent = me.user.name;
  const adminAvatar = document.getElementById("adminAvatar");
  if (adminAvatar) adminAvatar.textContent = initials(me.user.name);
  const greet = document.getElementById("adminGreeting");
  if (greet) {
    const h = new Date().getHours();
    greet.textContent = `${h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening"}, ${me.user.name.split(" ")[0]}`;
  }
  const startTab = (location.hash || "").replace("#", "");
  if (["overview", "orders", "products", "flash"].includes(startTab)) switchTab(startTab);
  await Promise.all([loadAnalytics(), loadAdminProducts(), loadAdminOrders()]);
  startAdminStream();
}

/* ------------------------------------------------------------------------
   ANALYTICS (computed by the server with SQL window functions)
   ------------------------------------------------------------------------ */
let ANALYTICS_DAYS = 30;

function setAnalyticsRange(days) {
  ANALYTICS_DAYS = days;
  document.querySelectorAll("#rangeSeg button").forEach(b => b.classList.toggle("active", Number(b.dataset.days) === days));
  loadAnalytics();
}

async function loadAnalytics() {
  const res = await fetch(`${API}/admin/analytics?days=${ANALYTICS_DAYS}`);
  const a = await readJson(res);
  if (a.error) { showToast(a.error, true); return; }
  ADMIN_CACHE.analytics = a;
  renderKpis(a);
  renderRevenueChart(a.revenueByDay || []);
  renderCategories(a.categories || []);
  renderPipeline(a.statusCounts || {});
  renderTopProducts(a.topProducts || []);
  renderLowStock(a.lowStock || []);
  renderCustomers(a.customers || {}, a.topCustomers || []);
}

function compactMoney(v) {
  v = Number(v || 0);
  if (v >= 1e7) return "₹" + (v / 1e7).toFixed(2) + " Cr";
  if (v >= 1e5) return "₹" + (v / 1e5).toFixed(2) + " L";
  if (v >= 1e3) return "₹" + (v / 1e3).toFixed(1) + "k";
  return "₹" + Math.round(v);
}

function deltaHtml(pct, label) {
  if (pct === null || pct === undefined) return `<span class="delta flat">New</span> no orders in the previous ${label}`;
  const up = pct >= 0;
  return `<span class="delta ${up ? "up" : "down"}">${ic(up ? "trendUp" : "trendDown", 13)} ${up ? "+" : ""}${pct}%</span> vs previous ${label}`;
}

function renderKpis(a) {
  const k = a.kpis || {};
  const label = `${a.days} days`;
  const set = (id, html) => { const el = document.getElementById(id); if (el) el.innerHTML = html; };
  set("kpiRevenue", compactMoney(k.revenue));
  set("kpiRevenueDelta", deltaHtml(k.revenueGrowthPct, label));
  set("kpiOrders", k.orders ?? 0);
  set("kpiOrdersDelta", deltaHtml(k.ordersGrowthPct, label));
  set("kpiAov", money(Math.round(k.avgOrderValue || 0)));
  set("kpiDiscounts", `${compactMoney(k.discountsGiven)} given in discounts`);
  set("kpiRepeat", `${k.repeatCustomerRatePct ?? 0}%`);
  set("kpiCancel", `${k.customers ?? 0} buyers · ${k.cancellationRatePct ?? 0}% cancelled`);
}

function renderRevenueChart(rows) {
  const box = document.getElementById("revChart");
  if (!box) return;
  const lbl = document.getElementById("revRangeLabel");
  if (lbl) lbl.textContent = `Last ${rows.length} days · excludes cancelled orders`;
  if (!rows.length) { box.innerHTML = `<p class="muted">No sales in this period.</p>`; return; }

  const W = 720, H = 220, padL = 46, padR = 46, padT = 14, padB = 26;
  const iw = W - padL - padR, ih = H - padT - padB;
  const maxDay = Math.max(1, ...rows.map(r => Number(r.revenue)));
  const maxRun = Math.max(1, ...rows.map(r => Number(r.runningRevenue)));
  const step = iw / rows.length;
  const bw = Math.max(2, Math.min(28, step * 0.62));
  const yDay = v => padT + ih - (v / maxDay) * ih;
  const yRun = v => padT + ih - (v / maxRun) * ih;
  const xs = i => padL + step * i + step / 2;

  const grid = [0, .25, .5, .75, 1].map(f => {
    const y = padT + ih - f * ih;
    return `<line x1="${padL}" x2="${W - padR}" y1="${y}" y2="${y}" class="rc-grid"/>
            <text x="${padL - 8}" y="${y + 4}" class="rc-axis" text-anchor="end">${compactMoney(maxDay * f)}</text>
            <text x="${W - padR + 8}" y="${y + 4}" class="rc-axis">${compactMoney(maxRun * f)}</text>`;
  }).join("");
  const peak = rows.reduce((m, r, i) => Number(r.revenue) > Number(rows[m].revenue) ? i : m, 0);
  const bars = rows.map((r, i) => {
    const v = Number(r.revenue), y = yDay(v);
    return `<rect x="${xs(i) - bw / 2}" y="${y}" width="${bw}" height="${Math.max(0, padT + ih - y)}" rx="${Math.min(5, bw / 3)}"
              class="rc-bar ${i === peak && v > 0 ? "peak" : ""}"><title>${r.date}: ${money(v)} · ${r.orders} order${r.orders === 1 ? "" : "s"}</title></rect>`;
  }).join("");
  const line = rows.map((r, i) => `${i ? "L" : "M"}${xs(i).toFixed(1)},${yRun(Number(r.runningRevenue)).toFixed(1)}`).join(" ");
  const every = Math.ceil(rows.length / 8);
  const showTick = i => i === rows.length - 1 || (i % every === 0 && rows.length - 1 - i >= every * 0.6);
  const ticks = rows.map((r, i) => showTick(i)
    ? `<text x="${xs(i)}" y="${H - 6}" class="rc-axis" text-anchor="middle">${new Date(r.date + "T00:00").toLocaleDateString("en-IN", { day: "numeric", month: "short" })}</text>` : "").join("");

  box.innerHTML = `<svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="none" role="img" aria-label="Revenue by day">
      ${grid}${bars}
      <path d="${line}" class="rc-line"/>
      <circle cx="${xs(rows.length - 1)}" cy="${yRun(Number(rows[rows.length - 1].runningRevenue))}" r="4" class="rc-dot"/>
      ${ticks}
    </svg>`;
}

function renderCategories(rows) {
  const box = document.getElementById("catBars");
  if (!box) return;
  box.innerHTML = rows.length
    ? rows.map(r => `
        <div class="hbar-row">
          <div class="top"><b>${escapeHtml(r.category)}</b><span class="muted">${compactMoney(r.revenue)} · ${r.sharePct}%</span></div>
          <div class="hbar-track"><div style="width:${r.sharePct}%"></div></div>
        </div>`).join("")
    : `<p class="muted" style="font-size:14px">No sales yet.</p>`;
}

const PIPELINE = [
  ["PLACED", "New"], ["PACKED", "Packed"], ["SHIPPED", "Shipped"],
  ["OUT_FOR_DELIVERY", "Out for delivery"], ["DELIVERED", "Delivered"], ["CANCELLED", "Cancelled"]
];

function renderPipeline(counts) {
  const box = document.getElementById("pipeline");
  if (!box) return;
  box.innerHTML = PIPELINE.map(([key, label]) => `
    <button class="pipe-step ${key.toLowerCase().replace(/_/g, "-")}" onclick="switchTab('orders'); setOrderFilter('${key}')">
      <b>${counts[key] || 0}</b><span>${label}</span>
    </button>`).join(`<span class="pipe-arrow">›</span>`);
}

function renderTopProducts(rows) {
  const box = document.getElementById("topProducts");
  if (!box) return;
  box.innerHTML = rows.length ? rows.map(r => `
    <div class="rank-row">
      <span class="rank-no">${r.rank}</span>
      <img src="images/${r.productId}.jpg" alt="" onerror="this.style.visibility='hidden'">
      <div class="rank-main">
        <b>${escapeHtml(r.name)}</b>
        <div class="rank-bar"><div style="width:${Math.max(3, r.sharePct)}%"></div></div>
      </div>
      <div class="rank-val"><b>${compactMoney(r.revenue)}</b><small>${r.units} sold</small></div>
    </div>`).join("") : `<p class="muted">No sales in this period.</p>`;
}

function renderLowStock(rows) {
  const box = document.getElementById("lowStock");
  if (!box) return;
  box.innerHTML = rows.length ? rows.map(r => `
    <div class="stock-row ${r.severity}">
      <div><b>${escapeHtml(r.name)}</b><small>${r.stock} in stock · ${Number(r.dailySales) > 0 ? `sells ~${r.dailySales}/day` : "no sales in 30 days"}</small></div>
      <span class="days-left">${r.stock <= 0 ? "Sold out" : r.daysLeft === null || r.daysLeft === undefined ? `${r.stock} left` : r.daysLeft < 1 ? "< 1 day" : `~${Math.round(r.daysLeft)} days`}</span>
    </div>`).join("") : `<div class="all-good">${ic("check", 18)} Every product has more than a month of stock.</div>`;
}

function renderCustomers(c, top) {
  const split = document.getElementById("custSplit");
  if (split) {
    const n = Number(c.newCustomers || 0), r = Number(c.returningCustomers || 0), t = Math.max(1, n + r);
    split.innerHTML = `
      <div class="split-bar"><div class="ret" style="width:${r / t * 100}%"></div><div class="new" style="width:${n / t * 100}%"></div></div>
      <div class="split-legend"><span><i class="ret"></i> Returning <b>${r}</b></span><span><i class="new"></i> New <b>${n}</b></span></div>`;
  }
  const box = document.getElementById("topCustomers");
  if (box) box.innerHTML = top.map(u => `
    <div class="rank-row slim">
      <span class="rank-no">${u.rank}</span>
      <span class="order-avatar sm">${initials(u.name)}</span>
      <div class="rank-main"><b>${escapeHtml(u.name)}</b><small>${u.orders} order${u.orders === 1 ? "" : "s"}</small></div>
      <div class="rank-val"><b>${compactMoney(u.spent)}</b></div>
    </div>`).join("");
}

async function loadAdminProducts() {
  const products = await fetch(`${API}/admin/products`).then(r => r.json());
  ADMIN_CACHE.products = products;
  if (!Array.isArray(products)) return;
  ADMIN_FILTERED_PRODUCTS = products;
  const pc = document.getElementById("productCount");
  if (pc) pc.textContent = `${products.filter(p => p.active !== false).length} active · ${products.length} total`;
  filterAdminProducts();
}

function renderAdminProducts(products) {
  const tbody = document.getElementById("adminProductBody");
  if (!tbody) return;
  tbody.innerHTML = "";
  const noResults = document.getElementById("adminNoProducts");
  if (noResults) noResults.style.display = products.length === 0 ? "block" : "none";
  products.forEach(p => {
    const isActive = p.active !== false;
    const tr = document.createElement("tr");
    if (!isActive) tr.style.opacity = "0.55";
    const pct = Math.min(100, Math.round((p.stock / 100) * 100));
    const low = p.stock <= 10;
    tr.innerHTML = `
      <td><code>${p.productId}</code></td>
      <td>
        <div class="adm-prod">
          <img src="images/${p.productId}.jpg" alt="" onerror="this.onerror=null;this.src='${productPlaceholder(p)}'">
          <span>${escapeHtml(p.name)}</span>
          ${!isActive ? '<span class="pill pill-red" style="height:22px">Inactive</span>' : ''}
        </div>
      </td>
      <td><span class="cat-pill">${escapeHtml(p.category)}</span></td>
      <td><b>${money(p.price)}</b></td>
      <td>
        <div class="adm-stock ${low ? "low" : ""}">
          <div class="track"><div style="width:${Math.max(4, pct)}%"></div></div>
          <span>${p.stock}</span>
        </div>
      </td>
      <td style="white-space:nowrap">
        <button class="tbl-btn edit" onclick="editProduct('${p.productId}')">${ic("edit", 14)} Edit</button>
        ${isActive
          ? `<button class="tbl-btn del" onclick="deleteProduct('${p.productId}')">${ic("trash", 14)} Delete</button>`
          : `<button class="tbl-btn restore" onclick="restoreProduct('${p.productId}')">${ic("rotate", 14)} Restore</button>`
        }
      </td>`;
    tbody.appendChild(tr);
  });
}

function filterAdminProducts() {
  const q = (document.getElementById("adminProductSearch")?.value || "").trim().toLowerCase();
  ADMIN_FILTERED_PRODUCTS = !q
    ? ADMIN_CACHE.products
    : ADMIN_CACHE.products.filter(p =>
        p.productId.toLowerCase().includes(q) ||
        p.name.toLowerCase().includes(q) ||
        p.category.toLowerCase().includes(q));
  renderAdminProducts(ADMIN_FILTERED_PRODUCTS);
}

/* ------------------------------------------------------------------------
   ORDERS: status workflow + live feed
   ------------------------------------------------------------------------ */
let ORDER_FILTER = "ALL";

async function loadAdminOrders() {
  const res = await fetch(`${API}/admin/orders`);
  const orders = await readJson(res);
  if (!Array.isArray(orders)) { showToast(orders.error || "Could not load orders", true); return; }
  ADMIN_CACHE.orders = orders;
  renderStatusFilter();
  filterAdminOrders();
}

function setOrderFilter(key) {
  ORDER_FILTER = key;
  renderStatusFilter();
  filterAdminOrders();
}

function renderStatusFilter() {
  const box = document.getElementById("statusFilter");
  if (!box) return;
  const counts = {};
  ADMIN_CACHE.orders.forEach(o => { counts[o.status] = (counts[o.status] || 0) + 1; });
  const chips = [["ALL", "All", ADMIN_CACHE.orders.length], ...PIPELINE.map(([k, l]) => [k, l, counts[k] || 0])];
  box.innerHTML = chips.map(([k, l, n]) =>
    `<button class="${ORDER_FILTER === k ? "active" : ""}" onclick="setOrderFilter('${k}')">${l} <span>${n}</span></button>`).join("");
}

function filterAdminOrders() {
  const q = (document.getElementById("adminOrderSearch")?.value || "").trim().toLowerCase();
  ADMIN_FILTERED_ORDERS = ADMIN_CACHE.orders.filter(o =>
    (ORDER_FILTER === "ALL" || o.status === ORDER_FILTER) &&
    (!q ||
      String(o.orderId).includes(q.replace("#", "")) ||
      (o.userName || "").toLowerCase().includes(q) ||
      (o.userEmail || "").toLowerCase().includes(q) ||
      (o.city || "").toLowerCase().includes(q) ||
      (o.couponCode || "").toLowerCase().includes(q)));
  renderAdminOrders(ADMIN_FILTERED_ORDERS);
}

function statusPillClass(s) {
  return { CANCELLED: "cancelled", DELIVERED: "delivered", OUT_FOR_DELIVERY: "out-for-delivery",
           SHIPPED: "shipped", PACKED: "packed" }[s] || "placed";
}

function renderAdminOrders(orders) {
  const list = document.getElementById("adminOrdersList");
  const count = document.getElementById("orderCount");
  const noResults = document.getElementById("adminNoOrders");
  if (!list) return;
  if (count) count.textContent = `${orders.length} of ${ADMIN_CACHE.orders.length}`;
  if (noResults) noResults.style.display = orders.length === 0 ? "block" : "none";
  list.innerHTML = orders.map(o => {
    const steps = ORDER_STEPS.findIndex(s => s.key === o.status);
    const last = (o.history || [])[(o.history || []).length - 1];
    return `
    <div class="order-card" id="admin-order-${o.orderId}">
      <div class="order-head">
        <div>
          <div class="order-customer">
            <span class="order-avatar">${initials(o.userName || "?")}</span>
            <div>
              <div class="order-id">${escapeHtml(o.userName || "Guest")} <span class="muted" style="font-weight:500">· #${o.orderId}</span></div>
              <div class="order-meta">${escapeHtml(o.userEmail || "no email")} · ${escapeHtml(o.city || "")}</div>
            </div>
          </div>
          <div class="order-submeta">
            <span class="amz-status-pill ${statusPillClass(o.status)}">${escapeHtml(o.statusLabel || o.status)}</span>
            ${o.orderSource === "FLASH_SALE" ? `<span class="amz-flash-tag">${ic("zap", 12)} Flash</span>` : ""}
            <span>${escapeHtml(o.createdAt || "")}</span>
            <span class="order-badge-side ${(o.customerType || 'regular').toLowerCase()}">${escapeHtml(o.customerType || "REGULAR")}</span>
            ${o.couponCode ? `<span class="amz-coupon">${escapeHtml(o.couponCode)}</span>` : ''}
            ${last && last.status !== "PLACED" ? `<span>Updated ${timeAgo(parseServerTime(last.changedAt))}</span>` : ""}
            ${o.status === 'CANCELLED' && o.cancelReason ? `<span>Reason: ${escapeHtml(o.cancelReason)}</span>` : ''}
          </div>
        </div>
        <div class="order-total">${money(o.finalAmount)}</div>
      </div>
      ${o.status !== "CANCELLED" ? `
      <div class="mini-track">
        ${ORDER_STEPS.map((s, i) => `<span class="${i <= steps ? "done" : ""}" title="${s.label}"></span>`).join("")}
      </div>` : ""}
      <div class="order-items">
        ${(o.items || []).map(it => `
          <div class="order-item-row">
            <span class="order-item-product">
              <code>${it.productId}</code>
              <b>${escapeHtml(it.productName || it.productId)}</b>
            </span>
            <span>× ${it.quantity}</span>
            <span>${money(it.unitPrice)}</span>
            <span>${money(it.lineTotal)}</span>
          </div>`).join("")}
      </div>
      <div class="order-foot">
        <div class="order-summary">
          <span>Subtotal: ${money(o.subtotal)}</span>
          <span>Discount: −${money(o.totalDiscount)}</span>
          <span>GST: ${money(o.gst)}</span>
        </div>
        <div class="order-actions">
          ${o.cancellable ? `<button class="tbl-btn del" onclick="adminCancelOrder(${o.orderId})">Cancel</button>` : ""}
          ${o.nextStatus ? `<button class="btn btn-dark btn-sm" onclick="advanceOrder(${o.orderId}, '${o.nextStatus}', this)">
              Mark as ${escapeHtml(o.nextStatusLabel)} ${ic("arrowRight", 15)}</button>` : ""}
        </div>
      </div>
    </div>`;
  }).join("");
}

async function changeOrderStatus(orderId, status, note) {
  const data = await postJson(`${API}/admin/orders/${orderId}/status`, { status, note: note || "" });
  if (data.error) { showToast(data.error, true); await loadAdminOrders(); return null; }
  const i = ADMIN_CACHE.orders.findIndex(o => o.orderId === orderId);
  if (i >= 0) ADMIN_CACHE.orders[i] = data;
  renderStatusFilter();
  filterAdminOrders();
  return data;
}

async function advanceOrder(orderId, status, btn) {
  if (btn) { btn.disabled = true; btn.textContent = "Updating…"; }
  const o = await changeOrderStatus(orderId, status);
  if (o) showToast(`Order #${orderId} → ${o.statusLabel}. Customer notified live.`);
  loadAnalytics();
}

async function adminCancelOrder(orderId) {
  const note = prompt(`Cancel order #${orderId}? Give a reason for the customer:`, "Out of stock");
  if (note === null) return;
  const o = await changeOrderStatus(orderId, "CANCELLED", note.trim() || "Cancelled by store");
  if (o) showToast(`Order #${orderId} cancelled, stock returned`);
  loadAnalytics();
  loadAdminProducts();
}

/* Live admin feed: new orders and status changes pushed over SSE. */
let ADMIN_STREAM = null, NEW_ORDERS = 0, ADMIN_RELOAD_TIMER = null;
function startAdminStream() {
  if (ADMIN_STREAM || !("EventSource" in window)) return;
  ADMIN_STREAM = new EventSource(`${API}/admin/orders/stream`);
  const chip = document.getElementById("liveChip");
  ADMIN_STREAM.onopen = () => chip?.classList.remove("off");
  ADMIN_STREAM.onerror = () => chip?.classList.add("off");
  const reloadSoon = () => {
    clearTimeout(ADMIN_RELOAD_TIMER);
    ADMIN_RELOAD_TIMER = setTimeout(() => { loadAdminOrders(); loadAnalytics(); loadAdminProducts(); }, 400);
  };
  ADMIN_STREAM.addEventListener("order-placed", ev => {
    let d = {}; try { d = JSON.parse(ev.data); } catch (_) {}
    showToast(`New order #${d.orderId}${d.customer ? " from " + d.customer : ""} · ${money(d.total)}`);
    if (document.querySelector('.tab-btn[data-tab="orders"]:not(.active)')) {
      NEW_ORDERS++;
      const b = document.getElementById("newOrdersBadge");
      if (b) { b.hidden = false; b.textContent = NEW_ORDERS; }
    }
    reloadSoon();
  });
  ADMIN_STREAM.addEventListener("order-status", reloadSoon);
  window.addEventListener("pagehide", () => { ADMIN_STREAM?.close(); ADMIN_STREAM = null; });
}

function switchTab(tab) {
  document.querySelectorAll(".admin-side .tab-btn[data-tab]").forEach(b =>
    b.classList.toggle("active", b.dataset.tab === tab));
  ["overview", "orders", "products", "flash"].forEach(t => {
    const el = document.getElementById(`tab-${t}`);
    if (el) el.style.display = t === tab ? "" : "none";
  });
  if (tab === "orders") {
    NEW_ORDERS = 0;
    const b = document.getElementById("newOrdersBadge");
    if (b) b.hidden = true;
  }
  if (tab === "flash") loadFlashAdmin();
  else stopFlashAdminTimer();
  if (history.replaceState) history.replaceState(null, "", `#${tab}`);
}

/* ------------------------------------------------------------------------
   FLASH SALES (admin)
   ------------------------------------------------------------------------ */
let FLASH_ADMIN_TIMER = null, FLASH_ADMIN = { sales: [], offset: 0 };

function stopFlashAdminTimer() { clearInterval(FLASH_ADMIN_TIMER); FLASH_ADMIN_TIMER = null; }

async function loadFlashAdmin() {
  const sel = document.getElementById("fs-product");
  if (sel && !sel.options.length) {
    sel.innerHTML = ADMIN_CACHE.products.filter(p => p.active !== false && p.stock > 0).map(p =>
      `<option value="${p.productId}" data-price="${p.price}" data-stock="${p.stock}">${escapeHtml(p.name)} — ${money(p.price)} (${p.stock} in stock)</option>`).join("");
    const start = document.getElementById("fs-start");
    if (start) {
      const d = new Date(Date.now() + 60 * 60 * 1000); d.setSeconds(0, 0);
      start.value = new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
    }
    updateFlashHint(true);
  }
  const data = await readJson(await fetch(`${API}/admin/flash-sales`));
  if (data.error) { showToast(data.error, true); return; }
  FLASH_ADMIN = { sales: data.sales || [], offset: Number(data.serverTimeMs) - Date.now() };
  renderFlashAdmin();
  stopFlashAdminTimer();
  FLASH_ADMIN_TIMER = setInterval(renderFlashAdmin, 1000);
}

function updateFlashHint(prefill) {
  const sel = document.getElementById("fs-product");
  const opt = sel?.selectedOptions[0];
  const price = document.getElementById("fs-price");
  const hint = document.getElementById("fsHint");
  if (!opt || !price || !hint) return;
  const regular = Number(opt.dataset.price);
  if (prefill === true || !price.value) price.value = Math.round(regular * 0.7);
  const deal = Number(price.value);
  const off = regular > 0 ? Math.round((1 - deal / regular) * 100) : 0;
  hint.innerHTML = deal >= regular
    ? `<span class="bad">Deal price must be below ${money(regular)}</span>`
    : `<b>${off}% off</b> the regular ${money(regular)} · ${opt.dataset.stock} units in stock`;
}

async function createFlashSale(e) {
  e.preventDefault();
  const btn = document.getElementById("fsSubmit");
  const body = {
    productId: document.getElementById("fs-product").value,
    salePrice: document.getElementById("fs-price").value,
    quantity: document.getElementById("fs-qty").value,
    perUserLimit: document.getElementById("fs-limit").value,
    durationMinutes: document.getElementById("fs-duration").value
  };
  if (document.getElementById("fs-start-mode").value === "later") {
    const t = new Date(document.getElementById("fs-start").value).getTime();
    if (!t) { showToast("Pick a start time", true); return false; }
    body.startsAtMs = t;
  }
  btn.disabled = true;
  const data = await postJson(`${API}/admin/flash-sales`, body);
  btn.disabled = false;
  if (data.error) { showToast(data.error, true); return false; }
  showToast(data.sale.phase === "LIVE" ? "Flash sale is live on the storefront ⚡" : "Flash sale scheduled");
  await loadAdminProducts();
  document.getElementById("fs-product").innerHTML = "";
  await loadFlashAdmin();
  return false;
}

async function endFlashSale(saleId) {
  if (!confirm("End this flash sale now? Unclaimed units go back to normal stock.")) return;
  const data = await postJson(`${API}/admin/flash-sales/${saleId}/end`, {});
  if (data.error) return showToast(data.error, true);
  showToast("Flash sale ended");
  loadFlashAdmin();
}

function fmtCountdown(ms) {
  ms = Math.max(0, ms);
  const s = Math.floor(ms / 1000), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = s % 60;
  const pad = n => String(n).padStart(2, "0");
  return h > 0 ? `${h}:${pad(m)}:${pad(sec)}` : `${pad(m)}:${pad(sec)}`;
}

function flashPhase(s, now) {
  if (s.phase === "ENDED") return "ENDED";
  if (now >= s.endsAtMs) return "ENDED";
  if (now < s.startsAtMs) return "UPCOMING";
  return s.remainingQty <= 0 ? "SOLD_OUT" : "LIVE";
}

function renderFlashAdmin() {
  const box = document.getElementById("flashAdminList");
  if (!box) return;
  const now = Date.now() + FLASH_ADMIN.offset;
  if (!FLASH_ADMIN.sales.length) {
    box.innerHTML = `<div class="chart-card admin-no-results">No flash sales yet. Launch one to put a deal on the homepage.</div>`;
    return;
  }
  box.innerHTML = FLASH_ADMIN.sales.map(s => {
    const phase = flashPhase(s, now);
    const claimedPct = s.totalQty ? Math.round(s.claimedQty / s.totalQty * 100) : 0;
    const soldPct = s.totalQty ? Math.round(s.soldQty / s.totalQty * 100) : 0;
    const timer = phase === "UPCOMING" ? `Starts in ${fmtCountdown(s.startsAtMs - now)}`
               : phase === "LIVE" || phase === "SOLD_OUT" ? `Ends in ${fmtCountdown(s.endsAtMs - now)}`
               : `Ended ${new Date(Math.min(s.endsAtMs, now)).toLocaleString("en-IN", { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" })}`;
    return `
      <div class="chart-card flash-row ${phase.toLowerCase()}">
        <img src="images/${s.productId}.jpg" alt="" onerror="this.style.visibility='hidden'">
        <div class="flash-row-main">
          <div class="flash-row-top">
            <b>${escapeHtml(s.productName)}</b>
            <span class="phase-pill ${phase.toLowerCase()}">${phase.replace("_", " ")}</span>
          </div>
          <div class="muted" style="font-size:13px">${money(s.salePrice)} <s>${money(s.regularPrice)}</s> · ${s.discountPercent}% off · max ${s.perUserLimit}/customer</div>
          <div class="flash-meter" title="${s.soldQty} sold, ${s.claimedQty - s.soldQty} reserved">
            <div class="claimed" style="width:${claimedPct}%"></div><div class="sold" style="width:${soldPct}%"></div>
          </div>
          <div class="flash-row-foot">
            <span><b>${s.soldQty}</b> sold · <b>${Math.max(0, s.claimedQty - s.soldQty)}</b> in checkout · <b>${s.remainingQty}</b> left of ${s.totalQty}</span>
            <span class="flash-timer">${ic("clock", 13)} ${timer}</span>
          </div>
        </div>
        ${phase !== "ENDED" ? `<button class="tbl-btn del" onclick="endFlashSale(${s.saleId})">End</button>` : ""}
      </div>`;
  }).join("");
}

function openProductModal() {
  document.getElementById("productModalTitle").textContent = "Add Product";
  document.getElementById("pm-mode").value = "create";
  document.getElementById("pm-id").value = "";
  document.getElementById("pm-name").value = "";
  document.getElementById("pm-category").value = "Electronics";
  document.getElementById("pm-price").value = "";
  document.getElementById("pm-stock").value = "";
  document.getElementById("pm-id").disabled = false;
  fetch(`${API}/admin/next-id`).then(r => r.json()).then(d => {
    if (d.productId) document.getElementById("pm-id").value = d.productId;
  });
  document.getElementById("productModal").classList.add("show");
}

function editProduct(pid) {
  const p = ADMIN_CACHE.products.find(x => x.productId === pid);
  if (!p) return;
  document.getElementById("productModalTitle").textContent = "Edit Product";
  document.getElementById("pm-mode").value = "update";
  document.getElementById("pm-id").value = p.productId;
  document.getElementById("pm-id").disabled = true;
  document.getElementById("pm-name").value = p.name;
  document.getElementById("pm-category").value = p.category;
  document.getElementById("pm-price").value = p.price;
  document.getElementById("pm-stock").value = p.stock;
  document.getElementById("productModal").classList.add("show");
}
function closeProductModal() {
  document.getElementById("productModal").classList.remove("show");
}

async function saveProduct(e) {
  e.preventDefault();
  const mode = document.getElementById("pm-mode").value;
  const productId = document.getElementById("pm-id").value.trim();
  const name      = document.getElementById("pm-name").value.trim();
  const category  = document.getElementById("pm-category").value;
  const price     = document.getElementById("pm-price").value;
  const stock     = document.getElementById("pm-stock").value;
  const url = mode === "create" ? `${API}/admin/product/create` : `${API}/admin/product/update`;
  const data = await postJson(url, { productId, name, category, price, stock });
  if (data.error) { showToast(data.error, true); return false; }
  showToast(mode === "create" ? "Product created" : "Product updated");
  closeProductModal();
  await loadAdminProducts();
  const stats = await fetch(`${API}/admin/stats`).then(r => r.json());
  const el = document.getElementById("statProducts");
  if (el) el.textContent = stats.totalProducts ?? 0;
  return false;
}

async function deleteProduct(pid) {
  if (!confirm(`Delete product ${pid}?`)) return;
  const res = await fetch(`${API}/admin/product?productId=${pid}`, { method: "DELETE" });
  const data = await res.json();
  if (data.error) return showToast(data.error, true);
  showToast("Product deleted");
  await loadAdminProducts();
}

async function restoreProduct(pid) {
  const data = await postJson(`${API}/admin/product/restore`, { productId: pid });
  if (data.error) return showToast(data.error, true);
  showToast("Product restored ✓");
  await loadAdminProducts();
}

/* ========================================================================
   FLASH DEALS (storefront)
   - Countdowns run on the server's clock (serverTimeMs), not the visitor's.
   - "Grab deal" sends an Idempotency-Key made once per click, so a retry or a
     double click can never reserve two units.
   - A reservation (hold) keeps the unit for 10 minutes while you check out.
   ======================================================================== */
const FLASH = { sales: [], holds: [], offset: 0, timer: null, poll: null, busy: {}, modal: null };

function flashNow() { return Date.now() + FLASH.offset; }

function newIdempotencyKey() {
  if (window.crypto && crypto.randomUUID) return crypto.randomUUID();
  const r = new Uint8Array(16);
  (window.crypto || {}).getRandomValues ? crypto.getRandomValues(r) : r.forEach((_, i) => r[i] = Math.random() * 256);
  return Array.from(r, b => b.toString(16).padStart(2, "0")).join("");
}

async function loadFlashDeals() {
  const section = document.getElementById("flash");
  if (!section) return;
  let data;
  try { data = await readJson(await fetch(`${API}/flash/active`)); } catch (e) { return; }
  if (data.error) return;
  FLASH.sales = data.sales || [];
  FLASH.holds = data.holds || [];
  FLASH.offset = Number(data.serverTimeMs) - Date.now();
  section.hidden = FLASH.sales.length === 0;
  renderFlashDeals();
  if (!FLASH.timer) FLASH.timer = setInterval(tickFlash, 1000);
  if (!FLASH.poll) FLASH.poll = setInterval(() => { if (!document.hidden) loadFlashDeals(); }, 20000);
}

function holdFor(saleId) {
  const now = flashNow();
  return FLASH.holds.find(h => h.saleId === saleId && h.status === "HELD" && h.expiresAtMs > now);
}

function renderFlashDeals() {
  const box = document.getElementById("flashCards");
  if (!box) return;
  const now = flashNow();
  box.innerHTML = FLASH.sales.map(s => {
    const phase = flashPhase(s, now);
    const hold = holdFor(s.saleId);
    const claimedPct = s.totalQty ? Math.round(s.claimedQty / s.totalQty * 100) : 0;
    const left = s.remainingQty;
    let cta;
    if (hold) {
      cta = `<button class="btn btn-lime btn-block" onclick="openHoldModal(${hold.holdId})">
               ${ic("lock", 16)} Checkout · <span class="tnum" data-countdown="${hold.expiresAtMs}">${fmtCountdown(hold.expiresAtMs - now)}</span></button>`;
    } else if (s.myUnits >= s.perUserLimit && phase !== "UPCOMING" && phase !== "ENDED") {
      cta = `<a class="btn btn-ghost-dark btn-block" href="profile.html#orders">${ic("check", 16)} You got this deal · track order</a>`;
    } else if (phase === "LIVE") {
      cta = `<button class="btn btn-lime btn-block" id="grab-${s.saleId}" onclick="grabDeal(${s.saleId})" ${FLASH.busy[s.saleId] ? "disabled" : ""}>
               ${ic("zap", 16)} ${FLASH.busy[s.saleId] ? "Reserving…" : "Grab deal"}</button>`;
    } else if (phase === "SOLD_OUT") {
      cta = `<button class="btn btn-ghost-dark btn-block" disabled>All claimed — unpaid units return in minutes</button>`;
    } else if (phase === "UPCOMING") {
      cta = `<button class="btn btn-ghost-dark btn-block" disabled>${ic("clock", 16)} Starts in <span data-countdown="${s.startsAtMs}">${fmtCountdown(s.startsAtMs - now)}</span></button>`;
    } else {
      cta = `<button class="btn btn-ghost-dark btn-block" disabled>Deal ended</button>`;
    }
    return `
      <article class="flash-card ${phase.toLowerCase()}">
        <a class="flash-img" href="product.html?id=${encodeURIComponent(s.productId)}">
          <img src="images/${s.productId}.jpg" alt="${escapeHtml(s.productName)}" onerror="this.style.visibility='hidden'">
          <span class="flash-off">−${s.discountPercent}%</span>
        </a>
        <div class="flash-body">
          <div class="flash-top">
            <span class="phase-pill ${phase.toLowerCase()}">${phase === "SOLD_OUT" ? "ALL CLAIMED" : phase}</span>
            ${phase === "LIVE" || phase === "SOLD_OUT"
              ? `<span class="flash-ends">Ends in <b data-countdown="${s.endsAtMs}">${fmtCountdown(s.endsAtMs - now)}</b></span>` : ""}
          </div>
          <h3>${escapeHtml(s.productName)}</h3>
          <div class="flash-price"><b>${money(s.salePrice)}</b><s>${money(s.regularPrice)}</s></div>
          <div class="flash-meter big"><div class="claimed" style="width:${claimedPct}%"></div></div>
          <div class="flash-stock">
            <span>${phase === "UPCOMING" ? `${s.totalQty} units at this price`
              : left > 0 ? `<b>${left}</b> of ${s.totalQty} left${left <= Math.max(3, s.totalQty * 0.2) ? " · going fast" : ""}`
              : `All ${s.totalQty} claimed`}</span>
            <span>Max ${s.perUserLimit} per customer</span>
          </div>
          ${cta}
        </div>
      </article>`;
  }).join("");
  renderFlashClock(now);
}

function renderFlashClock(now) {
  const clock = document.getElementById("flashClock");
  if (!clock) return;
  const live = FLASH.sales.filter(s => flashPhase(s, now) === "LIVE" || flashPhase(s, now) === "SOLD_OUT");
  const next = FLASH.sales.filter(s => flashPhase(s, now) === "UPCOMING").sort((a, b) => a.startsAtMs - b.startsAtMs)[0];
  let label, target;
  if (live.length) { label = "Ending in"; target = Math.min(...live.map(s => s.endsAtMs)); }
  else if (next) { label = "Next deal in"; target = next.startsAtMs; }
  else { clock.innerHTML = ""; return; }
  const ms = Math.max(0, target - now), t = Math.floor(ms / 1000);
  const parts = [Math.floor(t / 3600), Math.floor(t % 3600 / 60), t % 60].map(n => String(n).padStart(2, "0"));
  clock.innerHTML = `<small>${label}</small><div class="clock-digits">${parts.map((p, i) =>
    `<span>${p}</span>${i < 2 ? "<i>:</i>" : ""}`).join("")}</div>`;
}

function tickFlash() {
  const now = flashNow();
  // A sale changed phase or a hold ran out: fetch fresh numbers.
  const changed = FLASH.sales.some(s => {
    const was = s._phase; s._phase = flashPhase(s, now); return was && was !== s._phase;
  }) || FLASH.holds.some(h => h.status === "HELD" && h.expiresAtMs <= now && !h._expired && (h._expired = true));
  if (changed) { loadFlashDeals(); return; }
  document.querySelectorAll("[data-countdown]").forEach(el => {
    el.textContent = fmtCountdown(Number(el.dataset.countdown) - now);
  });
  renderFlashClock(now);
  tickHoldModal(now);
}

async function grabDeal(saleId) {
  await ensureUserLoaded();
  if (!CURRENT_USER) {
    try { sessionStorage.setItem("afterLogin", "index.html#flash"); } catch (_) {}
    showToast("Sign in to grab this deal");
    setTimeout(() => window.location.href = "login.html", 900);
    return;
  }
  if (FLASH.busy[saleId]) return;
  FLASH.busy[saleId] = true;
  renderFlashDeals();
  const key = newIdempotencyKey();
  const send = () => postJson(`${API}/flash/${saleId}/reserve`, { quantity: 1 }, { "Idempotency-Key": key });
  let data = await send();
  // A dropped connection is retried once with the SAME key, so it can't double-reserve.
  if (data.error && !data.status) data = await send();
  FLASH.busy[saleId] = false;
  if (data.error) {
    showToast(data.error, true);
    await loadFlashDeals();
    return;
  }
  FLASH.offset = Number(data.serverTimeMs) - Date.now();
  await loadFlashDeals();
  openHoldModal(data.hold.holdId);
}

async function openHoldModal(holdId) {
  const hold = FLASH.holds.find(h => h.holdId === holdId);
  const sale = hold && FLASH.sales.find(s => s.saleId === hold.saleId);
  if (!hold || !sale) { showToast("This reservation has expired", true); loadFlashDeals(); return; }
  closeHoldModal();
  const gst = Math.round(Number(sale.salePrice) * hold.quantity * 0.18 * 100) / 100;
  const total = Number(sale.salePrice) * hold.quantity + gst;
  const m = document.createElement("div");
  m.className = "modal-overlay show";
  m.id = "holdModal";
  m.innerHTML = `
    <div class="modal-box hold-modal" role="dialog" aria-modal="true" aria-labelledby="holdTitle">
      <button class="hold-x" onclick="closeHoldModal()" aria-label="Close">${ic("x", 18)}</button>
      <div class="hold-timer" id="holdTimer">
        <small>Reserved for you</small>
        <b data-countdown="${hold.expiresAtMs}">${fmtCountdown(hold.expiresAtMs - flashNow())}</b>
        <div class="hold-bar"><div id="holdBar"></div></div>
      </div>
      <div class="hold-product">
        <img src="images/${sale.productId}.jpg" alt="" onerror="this.style.visibility='hidden'">
        <div><b id="holdTitle">${escapeHtml(sale.productName)}</b>
          <div class="muted" style="font-size:13px">Qty ${hold.quantity} · ${money(sale.salePrice)} <s>${money(sale.regularPrice)}</s></div></div>
      </div>
      <form id="holdForm" onsubmit="return checkoutHold(event, ${hold.holdId})">
        <label for="h-addr">Address</label>
        <input id="h-addr" required maxlength="200" autocomplete="street-address" placeholder="House no., street, area">
        <div class="form-row">
          <div><label for="h-city">City</label><input id="h-city" required maxlength="60" autocomplete="address-level2"></div>
          <div><label for="h-state">State</label><input id="h-state" required maxlength="60" autocomplete="address-level1"></div>
        </div>
        <div class="form-row">
          <div><label for="h-pin">PIN code</label><input id="h-pin" required inputmode="numeric" pattern="[0-9]{6}" maxlength="6" autocomplete="postal-code"></div>
          <div><label for="h-phone">Phone</label><input id="h-phone" required inputmode="numeric" pattern="[0-9]{10}" maxlength="10" autocomplete="tel-national"></div>
        </div>
        <div class="hold-bill">
          <div><span>Deal price</span><span>${money(Number(sale.salePrice) * hold.quantity)}</span></div>
          <div><span>GST (18%)</span><span>${money(gst)}</span></div>
          <div class="total"><span>Total · pay on delivery</span><span>${money(total)}</span></div>
        </div>
        <button class="btn btn-dark btn-block btn-lg" type="submit" id="holdPay">${ic("lock", 17)} Place order</button>
        <button class="hold-release" type="button" onclick="releaseHold(${hold.holdId})">Release this deal for someone else</button>
      </form>
    </div>`;
  document.body.appendChild(m);
  FLASH.modal = { holdId, expiresAtMs: hold.expiresAtMs, totalMs: 10 * 60 * 1000 };
  m.addEventListener("click", e => { if (e.target === m) closeHoldModal(); });
  prefillHoldAddress();
  tickHoldModal(flashNow());
  setTimeout(() => document.getElementById("h-addr")?.focus(), 50);
}

async function prefillHoldAddress() {
  try {
    const orders = await readJson(await fetch(`${API}/user/orders`));
    const last = Array.isArray(orders) && orders.find(o => o.addressLine);
    if (!last) return;
    const set = (id, v) => { const el = document.getElementById(id); if (el && !el.value) el.value = v || ""; };
    set("h-addr", last.addressLine); set("h-city", last.city); set("h-state", last.state);
    set("h-pin", last.pincode); set("h-phone", last.phone);
  } catch (_) {}
}

function tickHoldModal(now) {
  if (!FLASH.modal) return;
  const left = FLASH.modal.expiresAtMs - now;
  const bar = document.getElementById("holdBar");
  if (bar) bar.style.width = `${Math.max(0, Math.min(100, left / FLASH.modal.totalMs * 100))}%`;
  const timer = document.getElementById("holdTimer");
  if (timer) timer.classList.toggle("urgent", left < 60000);
  if (left <= 0 && !FLASH.modal.done) {
    FLASH.modal.done = true;
    const form = document.getElementById("holdForm");
    if (form) form.innerHTML = `<div class="hold-expired">${ic("clock", 22)}<b>Your reservation ran out</b>
      <p>The unit went back to the deal. If any are left you can grab it again.</p>
      <button type="button" class="btn btn-dark btn-block" onclick="closeHoldModal()">Back to deals</button></div>`;
  }
}

function closeHoldModal() {
  document.getElementById("holdModal")?.remove();
  FLASH.modal = null;
}

async function checkoutHold(e, holdId) {
  e.preventDefault();
  const v = id => (document.getElementById(id)?.value || "").trim();
  const body = { addressLine: v("h-addr"), city: v("h-city"), state: v("h-state"), pincode: v("h-pin"), phone: v("h-phone") };
  if (!/^\d{6}$/.test(body.pincode)) { showToast("PIN code must be 6 digits", true); return false; }
  if (!/^\d{10}$/.test(body.phone)) { showToast("Phone number must be 10 digits", true); return false; }
  const btn = document.getElementById("holdPay");
  btn.disabled = true; btn.textContent = "Placing order…";
  const data = await postJson(`${API}/flash/holds/${holdId}/checkout`, body);
  if (data.error) {
    showToast(data.error, true);
    btn.disabled = false; btn.innerHTML = `${ic("lock", 17)} Place order`;
    if (data.status === 409 || data.status === 404) { closeHoldModal(); loadFlashDeals(); }
    return false;
  }
  if (FLASH.modal) FLASH.modal.done = true;
  const box = document.querySelector("#holdModal .modal-box");
  if (box) box.classList.add("done");
  if (box) box.innerHTML = `
    <div class="success-check"><svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="#0b0b0f" stroke-width="2.6"
      stroke-linecap="round" stroke-linejoin="round"><path d="M20 6 9 17l-5-5"/></svg></div>
    <h3 class="modal-title" style="font-size:26px">Deal secured!</h3>
    <p class="modal-message">Order <b>#${data.orderId}</b> is confirmed. Track it live from your account.</p>
    <div class="modal-actions">
      <button class="modal-btn cancel" onclick="closeHoldModal()">Keep shopping</button>
      <a class="modal-btn confirm" href="profile.html#orders" style="display:grid;place-items:center">Track order</a>
    </div>`;
  loadFlashDeals();
  return false;
}

async function releaseHold(holdId) {
  const data = await postJson(`${API}/flash/holds/${holdId}/release`, {});
  closeHoldModal();
  if (data.error) showToast(data.error, true); else showToast("Released — thanks for making room");
  loadFlashDeals();
}

/* ========================================================================
   BOOTSTRAP
   ======================================================================== */
(async function init() {
  if (PAGE === "admin") { await loadAdminDashboard(); return; }
  // login.html / signup.html are driven by auth.js
  if (PAGE === "login" || PAGE === "signup") return;

  await loadUserHeader();
  await loadCartCount();
  await loadMyWishlist();
  initScrollReveal();

  document.querySelectorAll(".rating-chip").forEach(chip => {
    chip.classList.toggle("active", chip.dataset.min === "0");
  });

  if (PAGE === "products") {
    loadFlashDeals().then(() => {
      if (location.hash === "#flash") document.getElementById("flash")?.scrollIntoView({ behavior: "smooth" });
    });
    await loadProducts();
    initSearchSuggestions();
  }
  else if (PAGE === "cart") { await refreshCart(); initCouponInputRestriction(); }
  else if (PAGE === "checkout") await loadCheckout();
  else if (PAGE === "profile") await loadProfile();
  else if (PAGE === "wishlist") await renderWishlist();
})();