#!/usr/bin/env bash
# API 측정: 엔드포인트를 하나씩 순서대로 재고 JSON 한 줄씩 저장한다.
#   ./measure-api.sh <N> <라벨> [엔드포인트...]
set -euo pipefail
cd "$(dirname "$0")"
N=$1 LABEL=$2; shift 2
[ $# -gt 0 ] || set -- list_first list_deep list_category list_popular detail my_orders
# 상세 조회 대상: 중간 id 이후 첫 번째 미삭제 상품 (삭제 상품이면 404라 측정이 안 됨)
DETAIL_ID=$(docker exec myfave-large-postgres psql -U postgres -d myfave_large -qAt -c \
  "select min(product_id) from products where product_id >= $((N / 2)) and product_id < $((N / 2 + 1000)) and deleted_at is null")
# 커서 측정 기준점: list_deep의 OFFSET 바로 앞 상품 (개선 전 스키마에서는 오래 걸려 필요할 때만 조회)
CURSOR_ID=
case " $* " in *" cursor_deep "*) CURSOR_ID=$(docker exec myfave-large-postgres psql -U postgres -d myfave_large -qAt -c \
  "select product_id from products where deleted_at is null order by created_at desc, product_id desc offset $((N / 2 - 1)) limit 1");; esac
OUT="../docs/results/large-data/$LABEL-$N-api.jsonl"; : > "$OUT"
# 시간 초과된 요청은 클라이언트가 끊어도 서버에서 계속 돈다 → 남은 쿼리를 취소하고 3초 연속 한가해질 때까지 기다린다
drain() {
  local idle=0
  while [ "$idle" -lt 3 ]; do
    local busy
    busy=$(docker exec myfave-large-postgres psql -U postgres -d myfave_large -qAt -c \
      "select count(pg_cancel_backend(pid)) from pg_stat_activity where datname='myfave_large' and state='active' and backend_type='client backend' and pid <> pg_backend_pid()")
    if [ "$busy" = 0 ]; then idle=$((idle + 1)); else idle=0; fi
    sleep 1
  done
}

for e in "$@"; do
  drain
  # 깊은 페이지는 요청마다 행 전체를 디스크에 정렬한다 → 1,000만 건에서 디스크가 차지 않게 1 VU로 고정
  VUS=10; [ "$e" = list_deep ] && VUS=1
  k6 run -q --no-usage-report -e ENDPOINT="$e" -e N="$N" -e LABEL="$LABEL" -e VUS="$VUS" -e CURSOR_ID="$CURSOR_ID" -e DETAIL_ID="$DETAIL_ID" ../k6/scenarios/large-read.js 2>/dev/null | grep '^{' | tee -a "$OUT"
done
