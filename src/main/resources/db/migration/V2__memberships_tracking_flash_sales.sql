-- V2: tables the code used but the original SQL never created,
-- plus order tracking and flash sales.
-- Runs on fresh databases (after V1) and on the existing hand-built database.

-- ---------------------------------------------------------------------------
-- Memberships, membership payments and wishlist
-- (IF NOT EXISTS: an existing database may already have created these by hand)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS memberships (
    user_id           INT PRIMARY KEY,
    tier              VARCHAR(20)  NOT NULL DEFAULT 'REGULAR',
    started_at        TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    renews_at         TIMESTAMP    NULL,
    auto_renew        BOOLEAN      NOT NULL DEFAULT TRUE,
    cancelled_at      TIMESTAMP    NULL,
    cancellation_note VARCHAR(200)
);

CREATE TABLE IF NOT EXISTS membership_payments (
    payment_id     INT AUTO_INCREMENT PRIMARY KEY,
    user_id        INT           NOT NULL,
    tier           VARCHAR(20)   NOT NULL,
    amount         DECIMAL(10,2) NOT NULL,
    payment_method VARCHAR(30)   NOT NULL,
    status         VARCHAR(20)   NOT NULL,
    paid_at        TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    invoice_no     VARCHAR(40)   NOT NULL,
    starts_at      TIMESTAMP     NULL,
    ends_at        TIMESTAMP     NULL
);

CREATE TABLE IF NOT EXISTS wishlist (
    user_id    INT         NOT NULL,
    product_id VARCHAR(10) NOT NULL,
    added_at   TIMESTAMP   DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, product_id)
);

-- ---------------------------------------------------------------------------
-- Order tracking: every status change is recorded (who, when, note)
-- ---------------------------------------------------------------------------
CREATE TABLE order_status_history (
    id         INT AUTO_INCREMENT PRIMARY KEY,
    order_id   INT          NOT NULL,
    status     VARCHAR(20)  NOT NULL,
    changed_at TIMESTAMP    NOT NULL,
    changed_by VARCHAR(120) NOT NULL,
    note       VARCHAR(200),
    FOREIGN KEY (order_id) REFERENCES orders(order_id)
);
CREATE INDEX idx_status_history_order ON order_status_history (order_id);

-- Where an order came from: the normal cart checkout or a flash sale
ALTER TABLE orders ADD COLUMN order_source VARCHAR(20) NOT NULL DEFAULT 'CART';

-- Old code faked "delivered" from the order date and also used 'ORDERED'.
-- Normalise every legacy status to the new state machine.
UPDATE orders SET status = 'PLACED'
 WHERE status IS NULL OR status NOT IN ('PLACED','PACKED','SHIPPED','OUT_FOR_DELIVERY','DELIVERED','CANCELLED');

-- Give existing orders a history so their timelines render
INSERT INTO order_status_history (order_id, status, changed_at, changed_by, note)
SELECT order_id, 'PLACED', COALESCE(created_at, CURRENT_TIMESTAMP), 'system', 'Imported order'
  FROM orders;
INSERT INTO order_status_history (order_id, status, changed_at, changed_by, note)
SELECT order_id, status, COALESCE(cancelled_at, created_at, CURRENT_TIMESTAMP), 'system', 'Imported status'
  FROM orders WHERE status <> 'PLACED';

-- ---------------------------------------------------------------------------
-- Flash sales
--   claimed_qty counts units that are reserved (held) or sold.
--   The CHECK constraint is a database-level guarantee against overselling.
-- ---------------------------------------------------------------------------
CREATE TABLE flash_sales (
    sale_id        INT AUTO_INCREMENT PRIMARY KEY,
    product_id     VARCHAR(10)   NOT NULL,
    sale_price     DECIMAL(10,2) NOT NULL,
    total_qty      INT           NOT NULL,
    claimed_qty    INT           NOT NULL DEFAULT 0,
    per_user_limit INT           NOT NULL DEFAULT 1,
    starts_at      TIMESTAMP     NOT NULL,
    ends_at        TIMESTAMP     NOT NULL,
    created_at     TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (product_id) REFERENCES products(product_id),
    CONSTRAINT chk_flash_claimed CHECK (claimed_qty >= 0 AND claimed_qty <= total_qty),
    CONSTRAINT chk_flash_qty CHECK (total_qty > 0),
    CONSTRAINT chk_flash_limit CHECK (per_user_limit > 0)
);
CREATE INDEX idx_flash_window ON flash_sales (starts_at, ends_at);

-- A hold reserves units for one buyer for a few minutes.
-- HELD -> CONSUMED (order placed) | RELEASED (buyer gave up) | EXPIRED (timer ran out)
CREATE TABLE stock_holds (
    hold_id         INT AUTO_INCREMENT PRIMARY KEY,
    sale_id         INT          NOT NULL,
    user_id         INT          NOT NULL,
    quantity        INT          NOT NULL,
    status          VARCHAR(12)  NOT NULL,
    expires_at      TIMESTAMP    NOT NULL,
    created_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    order_id        INT          NULL,
    idempotency_key VARCHAR(64)  NOT NULL,
    FOREIGN KEY (sale_id) REFERENCES flash_sales(sale_id),
    CONSTRAINT uq_hold_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT chk_hold_qty CHECK (quantity > 0)
);
CREATE INDEX idx_holds_sale_user ON stock_holds (sale_id, user_id);
CREATE INDEX idx_holds_status_expiry ON stock_holds (status, expires_at);
