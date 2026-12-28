-- 결제 조회용 인덱스 — PK와 idempotency_key 외에는 인덱스가 없어 모두 전체 스캔이었다
-- 주의: Flyway 미동작(기록용) — psql로 수동 적용. CONCURRENTLY는 트랜잭션 밖에서만 실행된다

-- 미결제 정리 작업 + PENDING 개수 메트릭: 전체의 약 0.1%만 담는 부분 인덱스
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_payments_pending
    ON payments (payment_id) WHERE payment_status = 'PENDING';

-- 결제 준비 시 주문의 진행 중 결제 확인
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_payments_orders_id
    ON payments (orders_id);

-- 웹훅의 PG 거래 ID 조회
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_payments_pg_tx
    ON payments (pg_transaction_id) WHERE pg_transaction_id IS NOT NULL;
