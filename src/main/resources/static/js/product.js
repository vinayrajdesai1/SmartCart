/* ========================================================================
   SmartCart — Product Detail Page
   ======================================================================== */

(async function initProductPage() {
  if (typeof PAGE === "undefined" || PAGE !== "product") return;

  const params = new URLSearchParams(window.location.search);
  const productId = params.get("id");
  const page = document.getElementById("productPage");

  const notFound = (msg) => {
    page.innerHTML = `
      <div class="empty-state" style="margin-top:20px">
        <div class="empty-ic">${icon("search", 30)}</div>
        <h3>${msg}</h3>
        <p>It may have been removed or the link is incorrect.</p>
        <a href="index.html#shop" class="btn btn-dark">Back to shop</a>
      </div>`;
  };

  if (!productId) return notFound("Product not found");

  try {
    const [product, rating, reviews, wishIds, all] = await Promise.all([
      fetch(`${API}/products/${encodeURIComponent(productId)}`).then(r => r.json()),
      fetch(`${API}/products/${encodeURIComponent(productId)}/rating`).then(r => r.json()).catch(() => ({ average: 0, count: 0 })),
      fetch(`${API}/products/${encodeURIComponent(productId)}/reviews`).then(r => r.json()).catch(() => []),
      fetch(`${API}/user/wishlist/ids`).then(r => r.json()).catch(() => []),
      fetch(`${API}/products`).then(r => r.json()).catch(() => [])
    ]);

    if (!product || product.error || !product.productId) return notFound("Product not found");

    window.CURRENT_PRODUCT = product;
    MY_WISHLIST = Array.isArray(wishIds) ? wishIds : [];
    ALL_PRODUCTS = Array.isArray(all) ? all : [];
    document.title = `${product.name} — SmartCart`;

    const safeRating = { average: Number(rating?.average) || 0, count: Number(rating?.count) || 0 };
    renderProductDetail(product, safeRating, MY_WISHLIST.includes(product.productId));
    renderReviewsSection(Array.isArray(reviews) ? reviews : []);
    renderRelated(product);
    updateWishlistBadge(MY_WISHLIST.length);
  } catch (e) {
    console.error(e);
    notFound("Could not load this product");
  }
})();

let PDP_QTY = 1;

function renderProductDetail(p, rating, inWishlist) {
  const outStock = p.stock <= 0;
  const lowStock = p.stock > 0 && p.stock <= 5;
  const meta = productMeta(p);
  const stockLabel = outStock ? "Out of stock" : lowStock ? `Only ${p.stock} left, order soon` : `In stock · ships in 24h`;
  const stockClass = outStock ? "qty-out" : lowStock ? "qty-low" : "qty-ok";
  const eta = new Date(Date.now() + 24 * 60 * 60 * 1000)
    .toLocaleDateString("en-IN", { weekday: "long", day: "numeric", month: "short" });
  const premium = Math.round(Number(p.price) * 0.95);
  const img = productImage(p);
  const ph = productPlaceholder(p);

  document.getElementById("productPage").innerHTML = `
    <nav class="crumbs">
      <a href="index.html">Home</a>${icon("chevronRight", 14)}
      <a href="index.html#shop" onclick="try{sessionStorage.setItem('sc_cat','${escapeHtml(p.category)}')}catch(_){}">${escapeHtml(p.category)}</a>${icon("chevronRight", 14)}
      <span>${escapeHtml(p.name)}</span>
    </nav>

    <div class="product-grid">
      <div class="product-gallery">
        <div class="product-image-main">
          <img src="${img}" alt="${escapeHtml(p.name)}" id="mainProductImage" onerror="this.onerror=null;this.src='${ph}'">
          ${p.price >= 5000 ? `<span class="pill pill-dark p-flag">Premium pick</span>` : ""}
        </div>
      </div>

      <div class="product-info">
        <div class="p-cat">${escapeHtml(p.category)} · SKU ${escapeHtml(p.productId)}</div>
        <h1 class="product-title">${escapeHtml(p.name)}</h1>
        <p class="product-tagline">${escapeHtml(meta.tagline)}</p>

        <div class="product-rating-row">
          ${renderStars(rating.average, 17)}
          <span>${rating.count > 0
            ? `<b style="color:var(--ink)">${rating.average.toFixed(1)}</b> · <a href="#reviewsSection">${rating.count} review${rating.count !== 1 ? "s" : ""}</a>`
            : "No reviews yet"}</span>
        </div>

        <div class="price-block">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap">
            <div>
              <div class="now">${money(p.price)}</div>
              <div class="tax">+ 18% GST at checkout · Free delivery</div>
            </div>
            <span class="qty-badge ${stockClass}">${stockLabel}</span>
          </div>
          <div class="member-prices">
            <div>Premium members<b>${money(premium)}</b></div>
            <div class="vip">VIP members<b>${money(vipPrice(p))}</b></div>
          </div>
        </div>

        <p class="product-desc">${escapeHtml(meta.desc)}</p>
        <ul class="highlights">
          ${meta.highlights.map(h => `<li><span class="ic-wrap">${icon("check", 13)}</span>${escapeHtml(h)}</li>`).join("")}
        </ul>

        <div class="product-actions">
          <div class="qty-stepper" aria-label="Quantity">
            <button onclick="pdpQty(-1)" aria-label="Decrease">${icon("minus", 15)}</button>
            <span id="pdpQty">1</span>
            <button onclick="pdpQty(1)" aria-label="Increase">${icon("plus", 15)}</button>
          </div>
          <button class="btn btn-dark btn-lg" ${outStock ? "disabled" : ""} onclick="pdpAdd(false)">
            ${icon("bag", 18)} ${outStock ? "Sold out" : "Add to bag"}
          </button>
          <button class="wishlist-btn ${inWishlist ? "active" : ""}" id="wishToggle"
                  onclick="toggleWishlist('${p.productId}', this)" aria-label="Wishlist">${icon("heart", 20)}</button>
        </div>
        ${outStock ? "" : `<button class="btn btn-lime btn-lg btn-block" style="margin-top:10px" onclick="pdpAdd(true)">Buy now ${icon("arrowRight", 18, "ic-move")}</button>`}

        <div class="delivery-line">${icon("truck", 18)} Order now, get it by <b>${eta}</b></div>

        <div class="product-trust">
          <div class="trust-item-sm">${icon("truck", 20)}<b>Free delivery</b><span>No minimum order</span></div>
          <div class="trust-item-sm">${icon("rotate", 20)}<b>7-day returns</b><span>Easy pickup</span></div>
          <div class="trust-item-sm">${icon("shield", 20)}<b>1-year warranty</b><span>Brand backed</span></div>
        </div>
      </div>
    </div>

    <div class="detail-split section" style="padding-top:64px">
      <div class="card-surface">
        <h3>About this product</h3>
        <p class="product-desc">${escapeHtml(meta.desc)}</p>
        <p class="product-desc" style="margin-top:12px">Every SmartCart order goes through our pricing engine: buy 5 or more for a bulk discount, spend ₹5,000+ on electronics for a category deal, and members save up to 10% before coupons.</p>
      </div>
      <div class="card-surface">
        <h3>Specifications</h3>
        <table class="specs">
          <tr><td>SKU</td><td>${escapeHtml(p.productId)}</td></tr>
          <tr><td>Category</td><td>${escapeHtml(p.category)}</td></tr>
          <tr><td>Availability</td><td>${outStock ? "Out of stock" : `${p.stock} units in stock`}</td></tr>
          <tr><td>Warranty</td><td>1 year manufacturer warranty</td></tr>
          <tr><td>Returns</td><td>7 days, free pickup</td></tr>
          <tr><td>Dispatch</td><td>Within 24 hours</td></tr>
        </table>
      </div>
    </div>

    <section class="product-reviews-wrap section" id="reviewsSection" style="padding-top:64px">
      <div class="section-head"><div><span class="eyebrow">Reviews</span><h2>What customers say</h2></div></div>
      <div id="reviewsList"></div>
    </section>

    <section class="section" id="relatedSection" style="padding-top:72px;display:none">
      <div class="section-head">
        <div><span class="eyebrow">You may also like</span><h2>More to explore</h2></div>
        <a href="index.html#shop" class="link-arrow">Shop all ${icon("arrowRight", 16)}</a>
      </div>
      <div class="grid grid-4" id="relatedGrid"></div>
    </section>
  `;
}

function pdpQty(delta) {
  const p = window.CURRENT_PRODUCT;
  const max = p ? Math.max(1, p.stock) : 99;
  PDP_QTY = Math.min(max, Math.max(1, PDP_QTY + delta));
  const el = document.getElementById("pdpQty");
  if (el) el.textContent = PDP_QTY;
}

async function pdpAdd(buyNow) {
  const p = window.CURRENT_PRODUCT;
  if (!p) return;
  const ok = await addToCart(p.productId, PDP_QTY);
  if (ok && buyNow) window.location.href = "cart.html";
}

function renderRelated(p) {
  const pool = ALL_PRODUCTS.filter(x => x.productId !== p.productId);
  const same = pool.filter(x => x.category === p.category);
  const rest = pool.filter(x => x.category !== p.category);
  const picks = same.concat(rest).slice(0, 4);
  if (!picks.length) return;
  document.getElementById("relatedSection").style.display = "";
  document.getElementById("relatedGrid").innerHTML =
    picks.map((x, i) => productCardHTML(x, { index: i, ratingPrefix: "rel" })).join("");
  picks.forEach(x => hydrateRatingEl(document.getElementById(`rel-${x.productId}`), x.productId, 13));
}

function renderReviewsSection(reviews) {
  const el = document.getElementById("reviewsList");
  if (!el) return;

  if (!reviews.length) {
    el.innerHTML = `
      <div class="empty-state">
        <div class="empty-ic">${icon("star", 28)}</div>
        <h3>No reviews yet</h3>
        <p>Bought this? Rate it from your orders page once it's delivered.</p>
      </div>`;
    return;
  }

  const avg = reviews.reduce((s, r) => s + r.rating, 0) / reviews.length;
  const rounded = Math.round(avg * 10) / 10;
  const dist = [0, 0, 0, 0, 0];
  reviews.forEach(r => { if (r.rating >= 1 && r.rating <= 5) dist[r.rating - 1]++; });
  const total = reviews.length;

  el.innerHTML = `
    <div class="reviews-layout">
      <aside class="reviews-summary-side card-surface">
        <div class="reviews-avg-num">${rounded.toFixed(1)}</div>
        <div class="reviews-avg-stars">${renderStars(rounded, 20)}</div>
        <div class="reviews-avg-count">Based on ${total} review${total !== 1 ? "s" : ""}</div>
        <div class="star-dist">
          ${[5, 4, 3, 2, 1].map(star => {
            const c = dist[star - 1];
            const pct = total > 0 ? (c / total) * 100 : 0;
            return `
              <div class="star-dist-row">
                <span>${star}★</span>
                <div class="star-dist-bar"><div style="width:${pct}%"></div></div>
                <span>${c}</span>
              </div>`;
          }).join("")}
        </div>
      </aside>

      <div class="reviews-list-side">
        ${reviews.map(r => `
          <div class="review-item">
            <div class="review-item-head">
              <div class="review-avatar">${escapeHtml(initials(r.userName || "?"))}</div>
              <div>
                <div class="review-user">${escapeHtml(r.userName || "Anonymous")}<span class="verified">${icon("check", 12)} Verified buyer</span></div>
                <div class="review-date">${escapeHtml((r.createdAt || "").substring(0, 10))}</div>
              </div>
            </div>
            <div>${renderStars(r.rating, 15)}</div>
            ${r.feedback ? `<div class="review-text">${escapeHtml(r.feedback)}</div>` : ""}
          </div>`).join("")}
      </div>
    </div>`;
}

function updateWishlistBadge(count) {
  const el = document.getElementById("wishCount");
  if (!el) return;
  if (count > 0) { el.textContent = count; el.style.display = "inline-block"; }
  else el.style.display = "none";
}
