-- 상품 목록 정렬용 인덱스 — ORDER BY와 같은 순서라 정렬 없이 앞에서부터 필요한 만큼만 읽는다
-- 주의: Flyway 미동작(기록용) — psql로 수동 적용. CONCURRENTLY는 트랜잭션 밖에서만 실행된다

-- 최신순 (기본)
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_products_latest
    ON products (created_at DESC, product_id DESC) WHERE deleted_at IS NULL;

-- 카테고리별 최신순
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_products_category_latest
    ON products (category_code, created_at DESC, product_id DESC) WHERE deleted_at IS NULL;

-- 인기순(like_count DESC, product_id DESC)은 추가하지 않는다:
-- 기존 idx_products_like_count로 0.22ms, 전용 인덱스(286MB)로 0.21ms — 1,000만 건 측정에서 이득이 없었다
