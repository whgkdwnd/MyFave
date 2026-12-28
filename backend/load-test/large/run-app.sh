#!/usr/bin/env bash
# 실험용 DB(5433/myfave_large)·Redis(6380)를 바라보는 앱을 실행한다.
#   PAYMENT_RECONCILE_INITIAL_DELAY_MS=0 ./run-app.sh   # 미결제 정리 작업을 기동 직후 실행
#   추가 인자는 Spring 인자로 전달된다. 예: --logging.level.org.hibernate.SQL=DEBUG
set -euo pipefail
cd "$(dirname "$0")/../.."

export JAVA_HOME="${LARGE_JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
./gradlew -q bootJar

export SPRING_PROFILES_ACTIVE=loadtest
export SPRING_DATASOURCE_URL='jdbc:postgresql://localhost:5433/myfave_large?options=-c%20statement_timeout=60000'
export SPRING_DATASOURCE_USERNAME=postgres SPRING_DATASOURCE_PASSWORD=postgres
export SPRING_DATA_REDIS_HOST=localhost SPRING_DATA_REDIS_PORT=6380
export LOADTEST_SEED_ENABLED=false
# Mock 결제 구현을 쓰지만, 실수로라도 실제 PortOne에 닿지 않게 한 번 더 막는다
export PORTONE_API_URL=http://localhost:9
# loadtest 프로파일에 없는 필수 설정은 더미 값으로 채운다
export MOBILE_PORTONE_CHANNEL_KEY_CARD=dummy MOBILE_PORTONE_CHANNEL_KEY_KAKAOPAY=dummy
export MOBILE_PORTONE_CHANNEL_KEY_NAVERPAY=dummy MOBILE_PORTONE_CHANNEL_KEY_TOSSPAY=dummy
export KAKAO_REDIRECT_URI=http://localhost:5173/oauth/kakao/callback
export PAYMENT_RECONCILE_INITIAL_DELAY_MS="${PAYMENT_RECONCILE_INITIAL_DELAY_MS:-86400000}"

exec "$JAVA_HOME/bin/java" -Xms1g -Xmx1g -jar build/libs/myfave-0.0.1-SNAPSHOT.jar "$@"
