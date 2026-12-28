#!/usr/bin/env bash
# V8~V10 인덱스가 쓰기에 주는 비용: 10만 행 INSERT 시간을 인덱스 없이/있이 3회씩 비교한다.
# 인덱스 삭제와 INSERT를 한 트랜잭션에서 하고 롤백하므로 데이터와 인덱스는 그대로 남는다. 앱을 끄고 실행할 것.
set -euo pipefail
cd "$(dirname "$0")"
OUT=../docs/results/large-data/write-cost.csv
echo "table,indexes,run,ms" > "$OUT"
insert_ms() { # <DROP 문> <INSERT 문>
  { echo "\\set ON_ERROR_STOP on"; echo "DO \$\$ BEGIN IF current_database() <> 'myfave_large' THEN RAISE EXCEPTION '실험 DB가 아님'; END IF; END \$\$;"
    echo "BEGIN;"; echo "$1"; echo "\\timing on"; echo "$2"; echo "\\timing off"; echo "ROLLBACK;"; } \
    | docker exec -i myfave-large-postgres psql -U postgres -d myfave_large -q | sed -nE 's/^Time: ([0-9.]+) ms.*/\1/p'
}
PRODUCTS="INSERT INTO products(created_at,updated_at,category_code,condition_code,description,is_soldout,like_count,price,product_name,short_review,size,stock_quantity,view_count,user_id)
SELECT now(),now(),category_code,condition_code,description,is_soldout,like_count,price,product_name,short_review,size,stock_quantity,view_count,user_id FROM products WHERE product_id <= 100000;"
IMAGES="INSERT INTO product_images(created_at,updated_at,image_url,is_main,sort_order,product_id)
SELECT now(),now(),image_url,is_main,sort_order,product_id FROM product_images WHERE product_img_id <= 100000;"
PAYMENTS="INSERT INTO payments(created_at,updated_at,delivery_fee,discount_price,idempotency_key,payment_method,payment_status,pg_fee,pg_provider,pg_transaction_id,refunded_amount,total_payment_price,total_product_price,orders_id)
SELECT now(),now(),delivery_fee,discount_price,'COST-'||payment_id,payment_method,payment_status,pg_fee,pg_provider,'COST-'||pg_transaction_id,refunded_amount,total_payment_price,total_product_price,orders_id FROM payments WHERE payment_id <= 100000;"
insert_ms "" "$PRODUCTS" >/dev/null; insert_ms "" "$IMAGES" >/dev/null; insert_ms "" "$PAYMENTS" >/dev/null # 예열
for run in 1 2 3; do
  echo "products,without,$run,$(insert_ms 'DROP INDEX idx_products_latest, idx_products_category_latest, idx_products_popular;' "$PRODUCTS")"
  echo "products,with,$run,$(insert_ms '' "$PRODUCTS")"
  echo "product_images,without,$run,$(insert_ms 'DROP INDEX idx_product_images_product;' "$IMAGES")"
  echo "product_images,with,$run,$(insert_ms '' "$IMAGES")"
  echo "payments,without,$run,$(insert_ms 'DROP INDEX idx_payments_pending, idx_payments_orders_id, idx_payments_pg_tx;' "$PAYMENTS")"
  echo "payments,with,$run,$(insert_ms '' "$PAYMENTS")"
done | tee -a "$OUT"
docker exec myfave-large-postgres psql -U postgres -d myfave_large -q -c 'VACUUM ANALYZE products' -c 'VACUUM ANALYZE product_images' -c 'VACUUM ANALYZE payments'
