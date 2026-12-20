-- =====================================================================
-- PracticeProd seed: fills the base schema (Flyway V1) with realistic volume.
-- Run through:  docker compose run --rm seed     (see scripts/seed/run-seed.sh)
-- psql variables (from .env SEED_*): :customers :products :orders :audit_logs :random_seed
--
-- DESTRUCTIVE: truncates every base table first, so each run starts from the same state.
-- Set-based (generate_series), no loops. setseed() makes random() repeatable.
--
-- Shape (deliberately realistic, several problems depend on it):
--   * orders are SKEWED: a few "big customers" own many orders (P066, P133-like hot keys)
--   * product.description ~1 KB (P071: big column you don't show)
--   * category tree: 20 roots x 10 children x 5 grandchildren (P016)
--   * statuses as strings (P084), money as NUMERIC (P008/P009)
--   * created_at spread over the last 365 days, timestamptz (P010/P082)
-- =====================================================================
\set ON_ERROR_STOP on
\timing on

SET synchronous_commit = off;          -- seed speed only; never in the app
SET session_replication_role = replica; -- skip FK triggers: data is consistent by construction (~2x faster)
SELECT setseed(:random_seed);

\echo '>> truncating base tables'
TRUNCATE payment, order_item, orders, users, customer, product, category, audit_log, outbox_event
    RESTART IDENTITY CASCADE;

-- ---------------------------------------------------------------------
\echo '>> category tree (20 x 10 x 5 = 1220 nodes)'
INSERT INTO category (id, name, parent_id)
SELECT r, 'Category ' || r, NULL
FROM generate_series(1, 20) r;

INSERT INTO category (id, name, parent_id)
SELECT 20 + (r - 1) * 10 + c, 'Category ' || r || '.' || c, r
FROM generate_series(1, 20) r, generate_series(1, 10) c;

INSERT INTO category (id, name, parent_id)
SELECT 220 + (p - 21) * 5 + g, 'Category ' || p || '.' || g, p
FROM generate_series(21, 220) p, generate_series(1, 5) g;

-- ---------------------------------------------------------------------
\echo '>> products'
INSERT INTO product (id, sku, name, description, price, stock, category_id, created_at, updated_at)
SELECT i,
       'SKU-' || lpad(i::text, 7, '0'),
       (ARRAY['Laptop','Phone','Headphones','Shirt','Shoes','Watch','Kettle','Backpack','Book','Lamp'])[1 + i % 10]
           || ' Model ' || i,
       repeat(md5(i::text), 32),                                   -- ~1 KB
       round((99 + random() * 99900)::numeric, 2),                 -- INR 99 .. 99,999
       (random() * 500)::int,
       221 + (i % 1000),                                           -- leaf categories
       now() - random() * interval '730 days',
       now() - random() * interval '30 days'
FROM generate_series(1, :products) i;

-- ---------------------------------------------------------------------
\echo '>> customers'
INSERT INTO customer (id, first_name, last_name, email, phone, city, state, created_at)
SELECT i,
       (ARRAY['Aarav','Vivaan','Aditya','Diya','Ananya','Ishaan','Saanvi','Rohan','Priya','Kabir'])[1 + i % 10],
       (ARRAY['Sharma','Patel','Reddy','Nair','Iyer','Das','Singh','Gupta','Mehta','Rao'])[1 + (i / 10) % 10],
       'customer' || i || '@example.com',
       '9' || lpad((i::bigint * 7919 % 1000000000)::text, 9, '0'),
       c.city, c.state,
       now() - random() * interval '1095 days'
FROM generate_series(1, :customers) i
JOIN (VALUES (0,'Bengaluru','KA'), (1,'Mumbai','MH'), (2,'Delhi','DL'), (3,'Chennai','TN'), (4,'Hyderabad','TS'),
             (5,'Pune','MH'), (6,'Kolkata','WB'), (7,'Ahmedabad','GJ'), (8,'Jaipur','RJ'), (9,'Bhubaneswar','OD'))
     AS c(k, city, state) ON c.k = i % 10;

-- ---------------------------------------------------------------------
\echo '>> users (one login per customer + 1 admin)'
INSERT INTO users (id, email, password_hash, role, customer_id, created_at)
SELECT i, 'customer' || i || '@example.com',
       '{noop}password',                                           -- P175 upgrades this
       'USER', i, now() - random() * interval '1095 days'
FROM generate_series(1, :customers) i;

INSERT INTO users (id, email, password_hash, role, customer_id)
VALUES (:customers + 1, 'admin@example.com', '{noop}admin', 'ADMIN', NULL);

-- ---------------------------------------------------------------------
\echo '>> orders (skewed: low customer ids own many more orders)'
INSERT INTO orders (id, customer_id, status, total, created_at, updated_at)
SELECT i,
       1 + floor(power(random(), 3) * :customers)::bigint,        -- skew towards "big customers"
       CASE WHEN r < 0.05 THEN 'NEW'
            WHEN r < 0.10 THEN 'PENDING_PAYMENT'
            WHEN r < 0.35 THEN 'PAID'
            WHEN r < 0.55 THEN 'SHIPPED'
            WHEN r < 0.92 THEN 'DELIVERED'
            ELSE 'CANCELLED' END,
       0, ts, ts
FROM (SELECT i, random() AS r, now() - random() * interval '365 days' AS ts
      FROM generate_series(1, :orders) i) s;

-- ---------------------------------------------------------------------
\echo '>> order items (1-4 per order)'
INSERT INTO order_item (order_id, product_id, quantity, unit_price)
SELECT x.order_id, x.product_id, x.quantity, p.price
FROM (SELECT o.id AS order_id,
             1 + floor(random() * :products)::bigint AS product_id,
             1 + floor(random() * 3)::int AS quantity
      FROM orders o, generate_series(1, 1 + (o.id % 4)::int) n) x
JOIN product p ON p.id = x.product_id;

\echo '>> order totals'
UPDATE orders o
SET total = t.total
FROM (SELECT order_id, sum(quantity * unit_price) AS total FROM order_item GROUP BY order_id) t
WHERE o.id = t.order_id;

-- ---------------------------------------------------------------------
\echo '>> payments'
INSERT INTO payment (order_id, amount, method, status, payment_ref, created_at)
SELECT o.id, o.total,
       (ARRAY['CARD','UPI','NET_BANKING','WALLET','COD'])[1 + (o.id % 5)::int],
       CASE WHEN o.status IN ('PAID','SHIPPED','DELIVERED') THEN 'SUCCEEDED'
            WHEN o.status = 'CANCELLED' THEN 'REFUNDED'
            WHEN o.id % 2 = 0 THEN 'FAILED'
            ELSE 'INITIATED' END,
       'PAY-' || md5(o.id::text),
       o.created_at + interval '2 minutes'
FROM orders o
WHERE o.status <> 'NEW';

-- ---------------------------------------------------------------------
\echo '>> audit log (old rows for purge problems)'
INSERT INTO audit_log (entity_type, entity_id, action, created_by, details, created_at)
SELECT (ARRAY['Order','Product','Customer','Payment'])[1 + i % 4],
       1 + i % 100000,
       (ARRAY['CREATE','UPDATE','DELETE','VIEW'])[1 + (i / 4) % 4],
       'customer' || (1 + i % 1000) || '@example.com',
       'seeded audit row ' || i,
       now() - random() * interval '730 days'
FROM generate_series(1, :audit_logs) i;

-- ---------------------------------------------------------------------
\echo '>> move identity sequences past the explicit ids'
SELECT setval(pg_get_serial_sequence('category', 'id'), (SELECT max(id) FROM category));
SELECT setval(pg_get_serial_sequence('product',  'id'), (SELECT max(id) FROM product));
SELECT setval(pg_get_serial_sequence('customer', 'id'), (SELECT max(id) FROM customer));
SELECT setval(pg_get_serial_sequence('users',    'id'), (SELECT max(id) FROM users));
SELECT setval(pg_get_serial_sequence('orders',   'id'), (SELECT max(id) FROM orders));

SET session_replication_role = origin;

\echo '>> FK sanity check (should all be 0)'
SELECT (SELECT count(*) FROM orders o     LEFT JOIN customer c ON c.id = o.customer_id WHERE c.id IS NULL) AS orphan_orders,
       (SELECT count(*) FROM order_item i LEFT JOIN product  p ON p.id = i.product_id  WHERE p.id IS NULL) AS orphan_items,
       (SELECT count(*) FROM payment pa   LEFT JOIN orders   o ON o.id = pa.order_id   WHERE o.id IS NULL) AS orphan_payments;

\echo '>> analyze'
ANALYZE;

\timing off
\echo ''
\echo '================ seed summary ================'
SELECT 'category' AS "table", count(*) AS "rows" FROM category
UNION ALL SELECT 'product',    count(*) FROM product
UNION ALL SELECT 'customer',   count(*) FROM customer
UNION ALL SELECT 'users',      count(*) FROM users
UNION ALL SELECT 'orders',     count(*) FROM orders
UNION ALL SELECT 'order_item', count(*) FROM order_item
UNION ALL SELECT 'payment',    count(*) FROM payment
UNION ALL SELECT 'audit_log',  count(*) FROM audit_log;

\echo 'Top 5 customers by order count (skew check):'
SELECT customer_id, count(*) AS orders FROM orders GROUP BY customer_id ORDER BY 2 DESC LIMIT 5;

SELECT pg_size_pretty(pg_database_size(current_database())) AS database_size;
