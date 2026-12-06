# SmartCart

A full-stack e-commerce store for desk and workspace gear, built with **Spring Boot 3, Spring Security, JDBC and MySQL**, with a hand-written HTML/CSS/JS front end.

## Features

| Area | What it does |
|---|---|
| **Accounts & security** | Spring Security sessions with customer and admin roles, BCrypt passwords (old SHA-256 hashes upgrade on next login), CSRF protection, login rate limiting, no secrets in the code |
| **Flash sales** | Limited units at a deal price. Reserving is a single atomic SQL update backed by a `CHECK` constraint, so it **cannot oversell** even with hundreds of simultaneous clicks. Idempotency keys make double-clicks safe, holds expire after 10 minutes, per-customer limits are enforced |
| **Live order tracking** | Placed → Packed → Shipped → Out for delivery → Delivered, with full history. Status changes reach the customer's browser instantly over **Server-Sent Events** |
| **Admin analytics** | Revenue with growth vs. the previous period, revenue chart, category split, order pipeline, top products, new vs. returning customers, low-stock forecast, CSV export |
| **Shop** | Catalogue, search and filters, cart, wishlist, reviews, coupons, Premium/VIP memberships with member pricing, GST billing |
| **Quality** | 56 automated tests (unit + integration, including a 200-shopper race test) and an HTTP load test |

**Tech:** Java 17, Spring Boot 3.2, Spring Security, JdbcTemplate, Flyway, MySQL 8 (H2 for demo/tests), JUnit 5, MockMvc.

---

## 1. What you need

- **Java 17 or newer** (check with `java -version`)
- **MySQL 8** (only for the real database; the demo mode needs nothing)
- **Git**

Maven does not need to be installed: the project ships with the Maven wrapper (`mvnw` / `mvnw.cmd`).

## 2. Get the code

```powershell
git clone https://github.com/vinayrajdesai1/SmartCart.git
cd SmartCart
```

## 3. Quick demo, no database needed

Runs on a built-in in-memory database filled with demo products, customers and orders.

```powershell
.\mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Open **http://localhost:8080/SmartCart/**

| Account | Email | Password |
|---|---|---|
| Admin | `admin@smartcart.dev` | `Admin@12345` |
| Customer | `priya@smartcart.dev` | `Demo@12345` |

Demo data is wiped every time the app stops.

## 4. Run with your MySQL database

### 4.1 Create an empty database

Open MySQL Workbench (or the `mysql` command line) and run:

```sql
CREATE DATABASE smartcart_v2;
```

Use a **new, empty** database. On first start the app creates every table and loads the product catalogue by itself (Flyway migrations in `src/main/resources/db/migration`). You do not need to run `smartCart.sql`.

### 4.2 Tell the app how to connect

The database password is **never written in the code**. It is read from environment variables:

| Variable | Example | Meaning |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/smartcart_v2?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC` | Which database |
| `DB_USER` | `root` | MySQL user |
| `DB_PASSWORD` | *your MySQL password* | MySQL password |
| `ADMIN_EMAIL` | `admin@smartcart.com` | First admin account, created on startup if there is no admin yet |
| `ADMIN_PASSWORD` | `Admin@12345` | Its password (8+ characters, a letter and a number) |

**PowerShell** (in the `SmartCart` folder):

```powershell
$env:DB_URL = "jdbc:mysql://localhost:3306/smartcart_v2?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER = "root"
$env:DB_PASSWORD = "your-mysql-password"
$env:ADMIN_EMAIL = "admin@smartcart.com"
$env:ADMIN_PASSWORD = "Admin@12345"
.\mvnw spring-boot:run
```

**Command Prompt (cmd)**:

```bat
set DB_URL=jdbc:mysql://localhost:3306/smartcart_v2?useSSL=false^&allowPublicKeyRetrieval=true^&serverTimezone=UTC
set DB_USER=root
set DB_PASSWORD=your-mysql-password
set ADMIN_EMAIL=admin@smartcart.com
set ADMIN_PASSWORD=Admin@12345
mvnw spring-boot:run
```

**IntelliJ IDEA**: Run → Edit Configurations → `SmartCartApplication` → *Environment variables* → paste
`DB_URL=jdbc:mysql://localhost:3306/smartcart_v2?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC;DB_USER=root;DB_PASSWORD=your-mysql-password;ADMIN_EMAIL=admin@smartcart.com;ADMIN_PASSWORD=Admin@12345`
and run it. Leave *Active profiles* empty (the `dev` profile switches to the in-memory database).

Open **http://localhost:8080/SmartCart/** and sign in with the admin email and password you set.
Customers create their own accounts with **Join free** in the header.

The variables only last for that terminal window. Set them again next time, or save them in the IntelliJ run configuration.

### 4.3 Using the old `smart_cart` database instead

Possible, but a fresh database is safer, because the old one was built by hand and may be missing columns. If you still want to:

1. Back it up first: `mysqldump -u root -p smart_cart > backup.sql`
2. Use `smart_cart` in `DB_URL`.
3. On first start Flyway marks the existing tables as version 1 and adds only the new tables and columns (version 2). If startup fails with a missing column, go back to a fresh database.

## 5. Tests

```powershell
.\mvnw test
```

Runs 56 tests on an in-memory database: security rules, the full order lifecycle, analytics numbers, and flash-sale edge cases (200 shoppers racing for 25 units, double-clicks, per-customer limits, expired holds, cancellations).

### Load test (optional, needs Python 3)

With the app running in demo mode:

```powershell
python load-test/flash_sale_load_test.py --shoppers 200 --units 25
```

It creates a flash sale, signs up 200 shoppers who all click at the same moment over real HTTP, and checks that exactly 25 get a unit and nothing is oversold.

## 6. Project layout

```
src/main/java/com/smartcart/
  config/       Spring Security, clock, scheduling
  controller/   REST endpoints (/api/...)
  service/      Business logic (orders, flash sales, analytics, live updates)
  dao/          SQL via JdbcTemplate
  security/     Password hashing, login rate limiting, admin bootstrap
  model/        Plain Java objects
  dev/          Demo data for the dev profile
src/main/resources/
  db/migration/ Flyway SQL migrations (database schema)
  static/       Front end: HTML pages, css/, js/, images/
src/test/       Unit and integration tests
load-test/      HTTP flash-sale load test
```

## 7. Troubleshooting

| Problem | Fix |
|---|---|
| `Access denied for user 'root'@'localhost'` | Wrong `DB_PASSWORD`, or the variables were set in a different terminal window |
| `Unknown database 'smartcart_v2'` | Run `CREATE DATABASE smartcart_v2;` first |
| `Public Key Retrieval is not allowed` | Keep `allowPublicKeyRetrieval=true` in `DB_URL` |
| `Communications link failure` | MySQL is not running. Start the MySQL80 service (Windows: Services app) |
| `Port 8080 was already in use` | Another app is on 8080. Stop it, or add `--server.port=8081`: `.\mvnw spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"` |
| `invalid target release: 17` | Install Java 17+ and make sure `JAVA_HOME` points to it |
| Admin login doesn't work on MySQL | `ADMIN_EMAIL` / `ADMIN_PASSWORD` are only used when no admin exists yet. If an admin already exists, sign in with that account |
