-- 적재 정합성 검사: psql -v n=<N> -f verify.sql  (어긋나면 오류로 종료)
\set ON_ERROR_STOP on
SELECT set_config('lab.n', :'n', false) \gset
CREATE TEMP TABLE checks(name text, actual bigint, expected bigint);

INSERT INTO checks
SELECT 'rows:products', count(*), :n FROM products
UNION ALL SELECT 'rows:product_images', count(*), :n * 2 FROM product_images
UNION ALL SELECT 'rows:users', count(*), :n / 10 FROM users
UNION ALL SELECT 'rows:orders', count(*), :n FROM orders
UNION ALL SELECT 'rows:order_items', count(*), :n * 2 FROM order_items
UNION ALL SELECT 'rows:payments', count(*), :n FROM payments
UNION ALL SELECT 'orphan:products.user_id', count(*), 0 FROM products c LEFT JOIN users p USING (user_id) WHERE p.user_id IS NULL
UNION ALL SELECT 'orphan:product_images.product_id', count(*), 0 FROM product_images c LEFT JOIN products p USING (product_id) WHERE p.product_id IS NULL
UNION ALL SELECT 'orphan:orders.user_id', count(*), 0 FROM orders c LEFT JOIN users p USING (user_id) WHERE p.user_id IS NULL
UNION ALL SELECT 'orphan:orders.final_payment_id', count(*), 0 FROM orders c LEFT JOIN payments p ON p.payment_id = c.final_payment_id WHERE c.final_payment_id IS NOT NULL AND p.payment_id IS NULL
UNION ALL SELECT 'orphan:order_items.orders_id', count(*), 0 FROM order_items c LEFT JOIN orders p USING (orders_id) WHERE p.orders_id IS NULL
UNION ALL SELECT 'orphan:order_items.product_id', count(*), 0 FROM order_items c LEFT JOIN products p USING (product_id) WHERE p.product_id IS NULL
UNION ALL SELECT 'orphan:payments.orders_id', count(*), 0 FROM payments c LEFT JOIN orders p USING (orders_id) WHERE p.orders_id IS NULL
UNION ALL SELECT 'products_with_exactly_one_main', count(*), :n FROM (SELECT product_id FROM product_images GROUP BY product_id HAVING count(*) FILTER (WHERE is_main) = 1) t
UNION ALL SELECT 'payments_pending', count(*), :n / 1000 FROM payments WHERE payment_status = 'PENDING'
UNION ALL SELECT 'pending_amount_13000', count(*), 0 FROM payments WHERE payment_status = 'PENDING' AND total_payment_price = 13000;

SELECT name, actual, expected, actual = expected AS ok FROM checks;
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM checks WHERE actual <> expected) THEN RAISE EXCEPTION '정합성 검사 실패'; END IF;
END $$;
