# 바다모여 API

[![test](https://github.com/commoner-choi/badamoyeo/actions/workflows/test.yml/badge.svg)](https://github.com/commoner-choi/badamoyeo/actions/workflows/test.yml)

**바다에 가기 전에, 하려는 활동에 맞는 장소를 예보로 골라 주는 서비스**의 백엔드입니다.
바다 여행·서핑·낚시·스쿠버·갯벌·해수욕 여섯 가지 체험의 해양 예보를 공공 API에서 모아 지도, 목록, 후기, AI 추천으로 보여 줍니다.

| 체험별 지도와 AI 추천 | 장소 상세와 후기 |
|---|---|
| ![체험별 지도와 AI 추천 카드가 있는 첫 화면](docs/images/dashboard.jpg) | ![예보 지표, 위치, 후기가 있는 장소 상세 화면](docs/images/spot-detail.jpg) |

<sub>화면을 보여 주려고 만든 시연 데이터입니다. 실제 예보나 후기가 아닙니다.</sub>

## 프로젝트와 맡은 일

- **기간**: 2026.05 ~ 06 팀 프로젝트. 끝난 뒤 다시 점검하며 2026.12까지 보완했습니다.
- **인원**: 2명 (백엔드 1, 프론트엔드 1)
- **맡은 일**: **백엔드 전체**. API 39개, DB 설계(테이블 12개), 예보 수집, 로그인, AI 연동, 테스트
- **화면**: 팀원이 만들었습니다. 저장소는 [bada-front](https://github.com/commoner-choi/bada-front)입니다.
- **원본**: [SSAFY GitLab](https://lab.ssafy.com/pjy008008/pjn_final_d4_t05) (SSAFY 계정이 있어야 열립니다)

## 해결한 문제

### 1. 예보 한 줄이 깨지면 그 체험의 예보를 모두 잃던 수집

- **문제**: 300건씩 받다가 한 번 실패하면 같은 구간을 더 작은 크기로 처음부터 다시 받았습니다. 그중 하나만 또 실패해도 이미 받은 예보까지 버렸습니다.
- **해결**: 256건씩 받고, 실패한 구간만 반으로 나눠 다시 받습니다. 받은 구간은 바로 저장합니다. 호출량 초과처럼 나누면 더 나빠지는 오류는 나누지 않습니다.
- **결과**: 300건 중 1건이 깨진 상황에서 **299건을 저장**하고 깨진 1건만 기록합니다. 공공 API가 통째로 멈추면 체험 하나에 400번까지 보내던 요청을 **69번**에서 멈춥니다. (자동 테스트로 재현한 값)
- 코드 [BlockFetcher](src/main/java/badamoyeo_api/ingestion/fetch/BlockFetcher.java) · 테스트 [BlockFetcherTest](src/test/java/badamoyeo_api/ingestion/fetch/BlockFetcherTest.java) · [자세히](docs/forecast.md)

### 2. 글 20건을 보여 주려고 47만 행을 읽던 목록

- **문제**: 장소 목록이 느릴 것으로 보고 먼저 재 보니 약 1ms였고, 실제로 느린 곳은 게시글 목록이었습니다. 정렬 인덱스를 더해도 MySQL이 장소 테이블부터 읽어 빨라지지 않았습니다.
- **해결**: 실행 계획을 보고 인덱스를 더하면서, 게시글부터 읽도록 조인 순서를 고정했습니다.
- **결과**: 최신순 첫 페이지 **354ms → 0.16ms**, 읽은 행 **471,203 → 118**. 읽는 행 수를 확인하는 테스트로 다시 느려지는 것을 막습니다. (글 10만 건을 만들어 넣고 잰 SQL 시간)
- 테스트 [PostMapperTest](src/test/java/badamoyeo_api/post/mapper/PostMapperTest.java) · [측정 기록](docs/perf/post-list-query.md)

### 3. 로그인 토큰이 새어 나가도 14일 동안 알 수 없던 문제

- **문제**: 로그인을 유지하는 토큰 하나를 14일 동안 그대로 썼습니다. 누가 복사해 써도 서버는 구별할 수 없었습니다.
- **해결**: 갱신할 때마다 새 토큰으로 바꾸고, 이미 바꾼 토큰이 다시 오면 복사된 것으로 보고 그 로그인을 끊습니다. 탭 여러 개가 동시에 갱신하는 정상 사용은 30초 유예와 행 잠금으로 구별합니다.
- **결과**: 같은 토큰으로 동시에 갱신해도 새 토큰은 하나만 생기고 모두 로그인이 유지됩니다. DB에는 토큰 원문 대신 해시만 저장합니다.
- 코드 [AuthService](src/main/java/badamoyeo_api/auth/service/AuthService.java) · 테스트 [RefreshTokenRotationApiTest](src/test/java/badamoyeo_api/auth/RefreshTokenRotationApiTest.java) · [자세히](docs/auth.md)

### 4. 예보가 나빠졌는데 AI 추천 1위로 남던 장소

- **문제**: 추천을 한 번 저장하면 다시 만들지 않아, 예보가 "매우나쁨"으로 바뀐 곳도 예전 이유와 함께 1위였습니다. 반대로 예보를 받을 때마다 새로 만들면 AI 사용료가 듭니다.
- **해결**: 추천의 근거가 된 종합 지수가 바뀐 날짜만 다시 만듭니다. 챗봇이 장소를 추천할 때도 AI는 검색 조건만 정하고, 장소 이름과 수치는 서버가 DB 값으로 채워 지어낼 수 없습니다.
- **결과**: 화면을 열 때는 저장된 추천만 읽으므로 AI가 멈춰도 첫 화면은 뜹니다. 갈 만한 곳이 없는 날은 추천을 비웁니다.
- 코드 [AiRecommendationService](src/main/java/badamoyeo_api/ai/recommendation/service/AiRecommendationService.java) · 테스트 [StaleRecommendationApiTest](src/test/java/badamoyeo_api/ai/recommendation/service/StaleRecommendationApiTest.java) · [자세히](docs/ai.md)

### 5. DB가 멈추면 DB와 상관없는 상태 확인까지 막히던 서버

- **문제**: DB를 끄고 200명이 동시에 요청하자, 기다리는 요청이 스레드를 모두 차지해 서버가 살아 있는지 묻는 요청도 29초 걸렸습니다.
- **해결**: DB 연결을 기다리는 시간을 30초에서 5초로 줄였습니다. 정상일 때 200명이 동시에 조회하면 가장 느린 응답이 3.5초여서 그보다 길게 잡았습니다.
- **결과**: 상태 확인 **29초 → 3초**, 정상일 때 실패는 0건. (노트북 한 대에서 잰 값)
- 테스트 [ConnectionWaitApiTest](src/test/java/badamoyeo_api/config/ConnectionWaitApiTest.java) · [자세히](docs/setup.md#docker로-실행)

이 밖에 올린 사진에서 [찍은 위치를 지우고](docs/posts-and-uploads.md), [비밀번호와 인증번호를 여러 번 넣어 보는 것](docs/auth.md)을 막았습니다.

## 구조

```mermaid
flowchart TB
    U[사용자] --> FE[Vue 화면]
    FE -->|REST API| BE[Spring Boot API<br/>이 저장소]
    BE --> DB[(MySQL)]
    MARINE[해양 예보 공공 API] -->|하루 네 번 수집| BE
    BE -->|추천·챗봇·분석| AI[OpenAI Responses API<br/>SSAFY GMS 경유]
```

화면을 열 때 공공 API를 부르지 않고 미리 받아 둔 예보를 보여 줍니다. 공공 API가 느리거나 멈춰도 화면은 뜹니다.

## 기술과 고른 이유

| 기술 | 이 서비스에 필요했던 것 |
|---|---|
| Java 21, Spring Boot 4 | REST API, 정해진 시각의 수집, 로그인을 한 서버에서 처리합니다. |
| MySQL 8.4 | 회원·글·댓글·예보가 서로 이어져 있고, 좋아요와 좋아요 수처럼 함께 바뀌어야 하는 값이 있습니다. 하루 네 번 다시 받는 예보는 유니크 키로 중복을 막습니다. |
| MyBatis | 지역·날짜·시간대·정렬에 따라 조건이 바뀌는 조회가 많아 SQL을 직접 다룹니다. 대신 단순한 저장도 SQL을 써야 합니다. |
| JWT와 로그인 유지 토큰 | 화면과 서버가 나뉘어 있어 요청마다 토큰으로 확인합니다. 탈퇴와 비밀번호 변경을 바로 적용하려고 DB도 함께 봅니다. |
| Flyway | 손으로 적용하던 변경 SQL 10개는 하나를 빠뜨려도 알 수 없었습니다. |
| Testcontainers | 행 잠금과 유니크 키는 실제 MySQL에서만 확인할 수 있습니다. |
| Redis, Kafka를 쓰지 않음 | 서버 한 대에서는 MySQL과 서버 메모리로 충분합니다. [언제 다시 볼지](docs/tech-choices.md)도 적었습니다. |

## 테스트

테스트 340개를 PR과 `main` push마다 GitHub Actions에서 돌립니다(2026-12-22 기준). API 테스트는 HTTP 요청부터 실제 MySQL까지 한 번에 확인합니다.

```bash
./gradlew test
```

MySQL을 컨테이너로 띄우므로 Docker가 켜져 있어야 합니다.

## 실행

Docker만 있으면 API와 MySQL을 함께 띄울 수 있습니다.

```bash
cp .env.example .env
```

`.env`의 `JWT_SECRET`에 `openssl rand -base64 48`로 만든 값을 넣고 실행합니다.

```bash
docker compose up -d --build
```

주소는 `http://localhost:8080`입니다. 장소와 예보는 공공 API 키를 넣어야 채워집니다. 환경변수와 직접 실행하는 방법은 [실행과 설정](docs/setup.md)에 있습니다.

## 남은 한계

- 수치는 모두 테스트나 노트북 한 대에서 잰 값입니다. 운영하며 얻은 값이 아닙니다.
- 서버 한 대를 기준으로 만들었습니다. 두 대로 늘리면 요청 한도와 수집이 겹치지 않게 막는 장치를 밖으로 옮겨야 합니다.
- 댓글 목록은 페이지를 나누지 않습니다.
- 이미 DB로 보낸 쿼리에는 시간 제한이 없습니다.

기능별 한계는 아래 문서에 따로 적었습니다.

## 자세한 문서

| 문서 | 내용 |
|---|---|
| [실행과 설정](docs/setup.md) | Docker, 환경변수, 상태 확인, DB 변경 방법 |
| [예보 수집과 조회](docs/forecast.md) | 구간 나누기, 오류 분류, 시간대별 예보 |
| [AI 챗봇·추천·분석](docs/ai.md) | 함수 호출, 추천을 다시 만드는 기준, 요청 한도 |
| [로그인과 계정 보안](docs/auth.md) | 토큰 바꾸기, 비밀번호 잠금, 이메일 인증번호 |
| [게시글과 사진](docs/posts-and-uploads.md) | 이어 받기, 위치 정보 지우기, 파일 정리 |
| [기술을 고른 이유](docs/tech-choices.md) | Redis와 Kafka를 쓰지 않는 이유 |
| [목록 조회 성능 측정](docs/perf/post-list-query.md) | 측정 조건, 실행 계획, 시도한 방법 비교 |
| [Postman 컬렉션](docs/postman/postman_collection.json) | API 요청 예시 |
