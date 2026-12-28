// 측정 대상 SQL — Hibernate가 실제로 보내는 문장과 같은 형태를 유지한다 (org.hibernate.SQL 로그 기준).
// baseline 결과는 product_id 보조 정렬을 추가하기 전 문장으로 측정했다.
const P = 'p.product_id,p.category_code,p.condition_code,p.created_at,p.deleted_at,p.description,p.is_soldout,p.like_count,p.price,p.product_name,p.short_review,p.size,p.stock_quantity,p.updated_at,p.user_id,p.view_count';
const I = 'i.product_img_id,i.created_at,i.image_url,i.is_main,i.product_id,i.sort_order,i.updated_at';
const O = 'o.orders_id,o.created_at,o.final_payment_id,o.order_number,o.order_status,o.order_type,o.updated_at,o.user_id,o.version';

export const queries = (n, deepAnchor) => ({
  list_first: `select ${P} from products p where p.deleted_at is null order by p.created_at desc,p.product_id desc fetch first 20 rows only`,
  list_deep: `select ${P} from products p where p.deleted_at is null order by p.created_at desc,p.product_id desc offset ${n / 2} rows fetch first 20 rows only`,
  cursor_first: `select * from products where deleted_at is null and (created_at,product_id) < ('9999-12-31T00:00:00Z',9223372036854775807) order by created_at desc,product_id desc limit 21`,
  // list_deep과 같은 위치(앞에서 N/2번째)의 상품을 기준점으로 쓴다
  cursor_deep: `select * from products where deleted_at is null and (created_at,product_id) < ('${deepAnchor?.createdAt}',${deepAnchor?.productId}) order by created_at desc,product_id desc limit 21`,
  list_count: `select count(p.product_id) from products p where p.deleted_at is null`,
  list_category: `select ${P} from products p where p.category_code='TOP' and p.deleted_at is null order by p.created_at desc,p.product_id desc fetch first 20 rows only`,
  list_popular: `select ${P} from products p where p.deleted_at is null order by p.like_count desc,p.product_id desc fetch first 20 rows only`,
  // 좋아요 0인 상품(약 24%)이 모두 동률인 구간 — 상위권만 재면 동률 정렬 비용이 드러나지 않는다
  list_popular_ties: `select ${P} from products p where p.deleted_at is null order by p.like_count,p.product_id fetch first 20 rows only`,
  thumb_one: `select ${I} from product_images i where i.product_id=${n} and i.is_main`,
  detail: `select ${P} from products p where p.product_id=${n / 2} and p.deleted_at is null`,
  detail_images: `select ${I} from product_images i where i.product_id=${n / 2} order by i.sort_order`,
  my_orders: `select ${O} from orders o where o.user_id=1 order by o.created_at desc fetch first 10 rows only`,
  my_orders_count: `select count(o.orders_id) from orders o where o.user_id=1`,
  pending_count: `select count(y.payment_id) from payments y where y.payment_status='PENDING'`,
  reconcile_scan: `select y.* from payments y where y.payment_status='PENDING' and y.created_at < now() - interval '30 minutes'`,
  reconcile_batch: `select y.* from payments y where y.payment_status='PENDING' and y.payment_id > 0 and y.created_at < now() - interval '30 minutes' order by y.payment_id fetch first 500 rows only`,
  payment_by_order: `select y.* from payments y where y.orders_id=${n / 2} and y.payment_status not in ('FAILED','CANCELLED')`,
  payment_by_pg_tx: `select y.* from payments y where y.pg_transaction_id='SEED-TX-${n / 2 + 1}'`,
});
