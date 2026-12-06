-- SmartCart base schema.
-- On a brand-new database Flyway runs this file first.
-- An existing database that was built by hand is "baselined" at version 1,
-- so this file is skipped there and only V2+ are applied.
-- Written in SQL that runs on both MySQL 8 and H2 (MySQL mode).

CREATE TABLE products (
    product_id VARCHAR(10)   PRIMARY KEY,
    name       VARCHAR(100)  NOT NULL,
    category   VARCHAR(50)   NOT NULL,
    price      DECIMAL(10,2) NOT NULL,
    stock      INT           NOT NULL,
    is_active  BOOLEAN       NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_products_stock CHECK (stock >= 0),
    CONSTRAINT chk_products_price CHECK (price >= 0)
);

CREATE TABLE coupons (
    code           VARCHAR(20)   PRIMARY KEY,
    discount_type  VARCHAR(10)   NOT NULL,
    discount_value DECIMAL(10,2) NOT NULL,
    min_cart_value DECIMAL(10,2) NOT NULL,
    max_discount   DECIMAL(10,2) NOT NULL,
    vip_only       BOOLEAN       NOT NULL DEFAULT FALSE
);

CREATE TABLE users (
    id            INT AUTO_INCREMENT PRIMARY KEY,
    name          VARCHAR(100) NOT NULL,
    email         VARCHAR(120) NOT NULL UNIQUE,
    password_hash VARCHAR(200) NOT NULL,
    customer_type VARCHAR(20)  NOT NULL DEFAULT 'REGULAR',
    is_admin      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE orders (
    order_id       INT AUTO_INCREMENT PRIMARY KEY,
    customer_type  VARCHAR(20),
    coupon_code    VARCHAR(20),
    subtotal       DECIMAL(10,2),
    total_discount DECIMAL(10,2),
    gst            DECIMAL(10,2),
    final_amount   DECIMAL(10,2),
    created_at     TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    user_id        INT,
    user_name      VARCHAR(100),
    user_email     VARCHAR(120),
    address_line   VARCHAR(255),
    city           VARCHAR(100),
    state          VARCHAR(100),
    pincode        VARCHAR(10),
    phone          VARCHAR(20),
    status         VARCHAR(20) DEFAULT 'PLACED',
    cancel_reason  VARCHAR(200),
    cancelled_at   TIMESTAMP NULL
);
CREATE INDEX idx_orders_user ON orders (user_id);
CREATE INDEX idx_orders_created ON orders (created_at);

CREATE TABLE order_items (
    id         INT AUTO_INCREMENT PRIMARY KEY,
    order_id   INT,
    product_id VARCHAR(10),
    quantity   INT,
    unit_price DECIMAL(10,2),
    line_total DECIMAL(10,2),
    FOREIGN KEY (order_id) REFERENCES orders(order_id)
);
CREATE INDEX idx_order_items_order ON order_items (order_id);

CREATE TABLE reviews (
    review_id  INT AUTO_INCREMENT PRIMARY KEY,
    order_id   INT DEFAULT NULL,
    product_id VARCHAR(20)  NOT NULL,
    user_id    INT          NOT NULL,
    user_name  VARCHAR(100),
    rating     TINYINT      NOT NULL,
    feedback   VARCHAR(500),
    created_at TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_user_product UNIQUE (user_id, product_id),
    CONSTRAINT chk_rating CHECK (rating BETWEEN 1 AND 5)
);
CREATE INDEX idx_reviews_product ON reviews (product_id);

INSERT INTO products (product_id, name, category, price, stock) VALUES
('P101','Wireless Mouse','Electronics',799.00,50),
('P102','Mechanical Keyboard','Electronics',2499.00,30),
('P103','USB-C Cable','Accessories',399.00,100),
('P104','Laptop Stand','Accessories',1499.00,25),
('P105','Webcam','Electronics',3299.00,20),
('P106','Headphones','Electronics',1999.00,40),
('P107','Office Chair','Furniture',8999.00,15),
('P108','Desk Lamp','Home',1299.00,35),
('P109','Notebook','Stationery',199.00,200),
('P110','Backpack','Accessories',1799.00,45),
('P111','Water Bottle','Home',699.00,80),
('P112','Monitor 24 inch','Electronics',10999.00,10),
('P113','Phone Stand','Accessories',599.00,60),
('P114','Keyboard Wrist Rest','Accessories',899.00,40),
('P115','Desk Mat','Home',999.00,50);

INSERT INTO coupons (code, discount_type, discount_value, min_cart_value, max_discount, vip_only) VALUES
('SAVE10','PERCENT',10,3000,1000,FALSE),
('SAVE15','PERCENT',15,7000,2000,FALSE),
('FLAT500','FLAT',500,5000,500,FALSE),
('VIP20','PERCENT',20,10000,3000,TRUE);
