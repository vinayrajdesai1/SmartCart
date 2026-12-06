"""
Flash-sale load test: N shoppers hit "Grab deal" at the same moment over real HTTP.

What it proves: however many people click at once, the number of successful
reservations never exceeds the units on sale (no overselling), and retries with
the same Idempotency-Key never reserve twice.

Needs only the Python standard library. Run against the dev profile:

    python load-test/flash_sale_load_test.py --shoppers 200 --units 25

It signs in as the admin, creates a fresh flash sale, signs up N shoppers,
releases them all at once, then checks the server's own numbers.
"""
import argparse
import http.cookiejar
import json
import threading
import time
import urllib.error
import urllib.request
import uuid

BASE = "http://localhost:8080/SmartCart/api"


class Client:
    """One browser: its own cookie jar (session + XSRF-TOKEN cookie)."""

    def __init__(self, base):
        self.base = base
        self.jar = http.cookiejar.CookieJar()
        self.http = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
        self.call("GET", "/user/me")  # the server issues the CSRF cookie here

    def csrf(self):
        return next((c.value for c in self.jar if c.name == "XSRF-TOKEN"), "")

    def call(self, method, path, body=None, headers=None):
        h = {"Content-Type": "application/json", **(headers or {})}
        if method != "GET":
            h["X-XSRF-TOKEN"] = self.csrf()
        data = json.dumps(body or {}).encode() if method != "GET" else None
        req = urllib.request.Request(self.base + path, data=data, headers=h, method=method)
        try:
            with self.http.open(req, timeout=30) as r:
                return r.status, json.loads(r.read() or b"{}")
        except urllib.error.HTTPError as e:
            raw = e.read()
            try:
                return e.code, json.loads(raw or b"{}")
            except ValueError:
                return e.code, {"error": raw[:200].decode(errors="replace")}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default=BASE)
    ap.add_argument("--shoppers", type=int, default=200)
    ap.add_argument("--units", type=int, default=25)
    ap.add_argument("--product", default="P109")
    ap.add_argument("--admin-email", default="admin@smartcart.dev")
    ap.add_argument("--admin-password", default="Admin@12345")
    args = ap.parse_args()

    admin = Client(args.base)
    s, r = admin.call("POST", "/user/login", {"email": args.admin_email, "password": args.admin_password})
    assert s == 200 and r.get("isAdmin"), f"admin login failed: {s} {r}"

    s, r = admin.call("POST", "/admin/flash-sales", {
        "productId": args.product, "salePrice": 99, "quantity": args.units,
        "perUserLimit": 1, "durationMinutes": 30})
    assert s == 200, f"could not create sale: {r}"
    sale_id = r["sale"]["saleId"]
    print(f"Sale #{sale_id}: {args.units} units of {args.product}")

    run = uuid.uuid4().hex[:8]
    print(f"Signing up {args.shoppers} shoppers...")
    shoppers = []
    for i in range(args.shoppers):
        c = Client(args.base)
        email = f"load-{run}-{i}@test.local"
        s, r = c.call("POST", "/user/signup", {"name": f"Load {i}", "email": email, "password": "Load@12345"})
        assert s == 200, f"signup failed: {r}"
        s, r = c.call("POST", "/user/login", {"email": email, "password": "Load@12345"})
        assert s == 200, f"login failed: {r}"
        shoppers.append(c)

    results, lock = [], threading.Lock()
    gate = threading.Event()

    def shop(c):
        key = str(uuid.uuid4())
        gate.wait()
        s1, r1 = c.call("POST", f"/flash/{sale_id}/reserve", {"quantity": 1}, {"Idempotency-Key": key})
        # A nervous double click: same key again must return the same hold.
        s2, r2 = c.call("POST", f"/flash/{sale_id}/reserve", {"quantity": 1}, {"Idempotency-Key": key})
        with lock:
            results.append((s1, r1, s2, r2))

    threads = [threading.Thread(target=shop, args=(c,)) for c in shoppers]
    for t in threads:
        t.start()
    started = time.perf_counter()
    gate.set()
    for t in threads:
        t.join()
    took = time.perf_counter() - started

    won = [r for r in results if r[0] == 200]
    refused = [r for r in results if r[0] == 409]
    other = [r for r in results if r[0] not in (200, 409)]
    replays_ok = all(r[2] == 200 and r[3]["hold"]["holdId"] == r[1]["hold"]["holdId"] for r in won)

    s, r = admin.call("GET", "/admin/flash-sales")
    sale = next(x for x in r["sales"] if x["saleId"] == sale_id)

    print(f"\n{len(results)} shoppers clicked within {took:.2f}s")
    print(f"  reserved:          {len(won)}")
    print(f"  refused (sold out): {len(refused)}")
    print(f"  other responses:   {len(other)} {other[:1]}")
    print(f"  server claimed:    {sale['claimedQty']} / {sale['totalQty']}")
    print(f"  double-click safe: {replays_ok}")

    ok = (len(won) == min(args.units, args.shoppers) and sale["claimedQty"] == len(won)
          and not other and replays_ok)
    print("\nPASS: no overselling, retries are idempotent" if ok else "\nFAIL")
    admin.call("POST", f"/admin/flash-sales/{sale_id}/end")
    raise SystemExit(0 if ok else 1)


if __name__ == "__main__":
    main()
