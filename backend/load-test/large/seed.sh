#!/usr/bin/env bash
# 실험 DB(myfave_large)를 비우고 N건 규모로 다시 채운다.   사용: ./seed.sh 100000|1000000|10000000
# - 값은 난수 대신 id의 해시로 만든다 → 몇 번을 돌려도, 나눠 넣어도 같은 데이터
# - FK 검사를 끄고 테이블별로 동시에 넣은 뒤 verify.sql로 정합성을 확인한다
set -euo pipefail
cd "$(dirname "$0")"

N="${1:-}"
case "$N" in 100000|1000000|10000000) ;; *) echo "사용: $0 100000|1000000|10000000" >&2; exit 1;; esac
CONTAINER=myfave-large-postgres
DB=myfave_large
U=$((N / 10))
BATCH=1000000
psql_() { docker exec -i "$CONTAINER" psql -U postgres -d "$DB" -v ON_ERROR_STOP=1 -qAt "$@"; }

[ "$(psql_ -c 'select current_database()')" = "myfave_large" ] || { echo "myfave_large가 아니어서 중단" >&2; exit 1; }

START=$SECONDS
psql_ <<SQL
DO \$\$ BEGIN IF current_database() <> 'myfave_large' THEN RAISE EXCEPTION '실험 DB가 아님'; END IF; END \$\$;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
SET client_min_messages = warning;
TRUNCATE users, products, product_images, orders, order_items, payments RESTART IDENTITY CASCADE;
-- u(id, salt): [0,1) 균등 분포 / ts(id, n, salt): id가 클수록 최근인 과거 2년의 시각(최대 60초 흔들림, 초 단위라 동률 존재)
CREATE OR REPLACE FUNCTION lab_u(id bigint, salt bigint) RETURNS float8 LANGUAGE sql IMMUTABLE PARALLEL SAFE AS
  'SELECT (hashint8extended(id, salt) & 1125899906842623)::float8 / 1125899906842624';
CREATE OR REPLACE FUNCTION lab_ts(id bigint, n bigint, salt bigint) RETURNS timestamptz LANGUAGE sql IMMUTABLE PARALLEL SAFE AS
  'SELECT to_timestamp(floor(1796083200 - (n - id)::float8 / n * 63072000 - lab_u(id, salt) * 60))';
SQL

# load <테이블> <총 행수> <INSERT 문 (:lo, :hi 구간)>
load() {
  local table=$1 total=$2 sql=$3 lo=1 hi t0=$SECONDS
  while [ "$lo" -le "$total" ]; do
    hi=$((lo + BATCH - 1)); [ "$hi" -gt "$total" ] && hi=$total
    printf 'SET session_replication_role = replica;\nSET synchronous_commit = off;\n%s\n' "$sql" \
      | psql_ -v lo="$lo" -v hi="$hi" -v n="$N" -v u="$U"
    lo=$((hi + 1))
  done
  echo "$table: ${total}행, $((SECONDS - t0))초"
}

load users "$U" "
INSERT INTO users(user_id, created_at, updated_at, email, name, nickname, password, phone)
SELECT i, lab_ts(i, :u, 1), lab_ts(i, :u, 1), 'loadtest' || i || '@myfave.test', '부하' || i, 'lt-' || i,
       h.pw, '010-' || lpad((i / 10000)::text, 4, '0') || '-' || lpad((i % 10000)::text, 4, '0')
FROM (SELECT crypt('Password123!', '\$2a\$10\$abcdefghijklmnopqrstuu') AS pw) h, generate_series(:lo::bigint, :hi) i;" &
P1=$!
load products "$N" "
INSERT INTO products(product_id, created_at, updated_at, category_code, condition_code, deleted_at, description, is_soldout,
                     like_count, price, product_name, short_review, size, stock_quantity, view_count, user_id)
SELECT i, t, t, (ARRAY['TOP','BOTTOM','OUTER','ACCESSORY'])[1 + floor(lab_u(i, 11) * 4)::int],
       (ARRAY['S_GRADE','A_GRADE','B_GRADE','C_GRADE'])[1 + floor(lab_u(i, 12) * 4)::int],
       CASE WHEN lab_u(i, 13) < 0.05 THEN t + interval '1 day' END,
       '실험용 상품 설명 ' || i || ' ' || repeat(md5(i::text), 4), so,
       floor(power(lab_u(i, 15), 8) * 100000)::bigint, 5000 + floor(lab_u(i, 16) * 950)::int * 100,
       '상품 ' || i, '한 줄 후기 ' || i, 'FREE', CASE WHEN so THEN 0 ELSE 1 END,
       floor(power(lab_u(i, 17), 8) * 1000000)::bigint, 1
FROM (SELECT i, lab_ts(i, :n, 10) AS t, lab_u(i, 14) < 0.10 AS so FROM generate_series(:lo::bigint, :hi) i) s;" &
P2=$!
load product_images "$((N * 2))" "
INSERT INTO product_images(product_img_id, created_at, updated_at, image_url, is_main, sort_order, product_id)
SELECT i, t, t, 'https://cdn.example.test/products/' || md5(i::text) || '.jpg', i % 2 = 1, 2 - (i % 2)::int, (i + 1) / 2
FROM (SELECT i, lab_ts((i + 1) / 2, :n, 10) AS t FROM generate_series(:lo::bigint, :hi) i) s;" &
P3=$!
load orders "$N" "
INSERT INTO orders(orders_id, created_at, updated_at, order_number, order_status, order_type, version, final_payment_id, user_id)
SELECT i, t, t, 'SEED-' || lpad(i::text, 12, '0'),
       CASE WHEN i % 1000 = 0 THEN 'PENDING'
            ELSE (ARRAY['PAID','SHIPPING','DELIVERY_COMPLETED','PURCHASE_CONFIRMED','PURCHASE_CONFIRMED',
                        'PURCHASE_CONFIRMED','PURCHASE_CONFIRMED','PURCHASE_CONFIRMED','PURCHASE_CONFIRMED','PURCHASE_CONFIRMED'])[1 + floor(lab_u(i, 21) * 10)::int] END,
       CASE WHEN lab_u(i, 22) < 0.7 THEN 'CART' ELSE 'DIRECT' END, 0,
       CASE WHEN i % 1000 <> 0 THEN i END, 1 + floor(power(lab_u(i, 23), 3) * :u)::bigint
FROM (SELECT i, lab_ts(i, :n, 20) AS t FROM generate_series(:lo::bigint, :hi) i) s;" &
P4=$!
load order_items "$((N * 2))" "
INSERT INTO order_items(order_items_id, created_at, price, product_name, orders_id, product_id)
SELECT i, lab_ts((i + 1) / 2, :n, 20), 5000 + floor(lab_u(p, 16) * 950)::int * 100, '상품 ' || p, (i + 1) / 2, p
FROM (SELECT i, 1 + floor(power(lab_u(i, 31), 3) * :n)::bigint AS p FROM generate_series(:lo::bigint, :hi) i) s;" &
P5=$!
load payments "$N" "
INSERT INTO payments(payment_id, created_at, updated_at, delivery_fee, discount_price, idempotency_key, paid_at, payment_method,
                     payment_status, pg_fee, pg_provider, pg_transaction_id, receipt_url, refunded_amount,
                     total_payment_price, total_product_price, orders_id)
SELECT i, t, t, 3000, 0, 'SEED-' || i, CASE WHEN done THEN t + interval '1 minute' END,
       (ARRAY['CARD','TOSS_PAY','KAKAO_PAY','NAVER_PAY'])[1 + floor(lab_u(i, 41) * 4)::int],
       CASE WHEN done THEN 'COMPLETED' ELSE 'PENDING' END, 0, 'PORTONE',
       CASE WHEN done THEN 'SEED-TX-' || i END, CASE WHEN done THEN 'https://receipt.example.test/' || i END, 0,
       amount + 3000, amount, i
FROM (SELECT i, lab_ts(i, :n, 20) AS t, i % 1000 <> 0 AS done,
             -- loadtest Mock은 항상 13000원을 돌려주므로 총액이 13000이 되지 않게 끝자리를 50으로 둔다
             20050 + floor(lab_u(i, 42) * 950)::int * 100 AS amount
      FROM generate_series(:lo::bigint, :hi) i) s;" &
P6=$!
for p in $P1 $P2 $P3 $P4 $P5 $P6; do wait "$p"; done

psql_ <<'SQL'
SELECT setval(pg_get_serial_sequence('users','user_id'), max(user_id)) FROM users \g /dev/null
SELECT setval(pg_get_serial_sequence('products','product_id'), max(product_id)) FROM products \g /dev/null
SELECT setval(pg_get_serial_sequence('product_images','product_img_id'), max(product_img_id)) FROM product_images \g /dev/null
SELECT setval(pg_get_serial_sequence('orders','orders_id'), max(orders_id)) FROM orders \g /dev/null
SELECT setval(pg_get_serial_sequence('order_items','order_items_id'), max(order_items_id)) FROM order_items \g /dev/null
SELECT setval(pg_get_serial_sequence('payments','payment_id'), max(payment_id)) FROM payments \g /dev/null
VACUUM ANALYZE users; VACUUM ANALYZE products; VACUUM ANALYZE product_images;
VACUUM ANALYZE orders; VACUUM ANALYZE order_items; VACUUM ANALYZE payments;
CHECKPOINT;
SQL
echo "--- 크기 (테이블 / 인덱스)"
psql_ -c "SELECT relname || ': ' || pg_size_pretty(pg_table_size(relid)) || ' / ' || pg_size_pretty(pg_indexes_size(relid))
          FROM pg_stat_user_tables WHERE relname IN ('users','products','product_images','orders','order_items','payments') ORDER BY 1" \
      -c "SELECT 'DB 전체: ' || pg_size_pretty(pg_database_size(current_database()))"
psql_ -v n="$N" < verify.sql
echo "총 $((SECONDS - START))초"
