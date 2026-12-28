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
OUT="../docs/results/large-data/$LABEL-$N-api.jsonl"; : > "$OUT"
for e in "$@"; do
  k6 run -q --no-usage-report -e ENDPOINT="$e" -e N="$N" -e LABEL="$LABEL" -e DETAIL_ID="$DETAIL_ID" ../k6/scenarios/large-read.js 2>/dev/null | grep '^{' | tee -a "$OUT"
done
