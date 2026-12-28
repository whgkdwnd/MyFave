-- 상품별 이미지 조회 (목록의 대표 이미지, 상세의 이미지 목록)
-- FK에는 인덱스가 자동으로 생기지 않아, 상품 하나의 이미지를 찾을 때마다 테이블 전체를 읽었다
-- 주의: Flyway 미동작(기록용) — psql로 수동 적용. CONCURRENTLY는 트랜잭션 밖에서만 실행된다
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_product_images_product
    ON product_images (product_id, sort_order);
