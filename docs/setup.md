# 실행과 설정

[README로 돌아가기](../README.md)

Docker로 띄우는 법, 환경변수, 테스트, DB 변경 방법을 적었습니다.

## Docker로 실행

Docker만 있으면 API와 MySQL을 함께 띄울 수 있습니다. 테이블은 서버가 뜰 때 Flyway가 만듭니다.

```bash
cp .env.example .env
```

`.env`의 `JWT_SECRET`에 `openssl rand -base64 48`로 만든 값을 넣은 뒤 실행합니다.

```bash
docker compose up -d --build
```

- 주소는 `http://localhost:8080`입니다. 포트가 겹치면 `.env`에 `API_PORT=18080`처럼 적습니다.
- 장소와 예보는 `OPENAPI_MARINE_SERVICE_KEY`를 넣어야 수집됩니다. 없으면 목록이 비어 있습니다.
- 가입·비밀번호 찾기 인증 메일은 밖으로 나가지 않고 함께 뜬 Mailpit에 모입니다. `http://localhost:8025`에서 읽습니다(포트는 `MAILPIT_PORT`).
- `docker compose down`은 데이터를 남기고, `docker compose down -v`는 DB와 업로드 이미지까지 지웁니다.
- Mailpit은 `localhost:1025`도 엽니다. 서버만 `./gradlew bootRun`으로 띄워도 같은 메일함으로 받습니다.
- 스키마가 바뀌면 서버를 다시 띄울 때 새 변경만 적용됩니다. Flyway를 넣기 전에 만든 볼륨은 [DB 변경](#db-변경)의 방법으로 한 번 넘겨받거나 `down -v`로 새로 만듭니다.
- 상태 확인 주소는 로그인 없이 열려 있고, 상태(`UP`/`DOWN`)만 알려 줍니다. 다른 관리 주소(`/actuator/env` 등)는 열지 않습니다.
  - `/actuator/health/liveness`: 프로세스만 봅니다. DB가 잠깐 끊겼다고 서버를 재시작하면 모든 서버가 함께 재시작을 반복하므로 DB는 보지 않습니다.
  - `/actuator/health/readiness`: DB 연결까지 봅니다. DB가 끊기면 `503`이 되어 그 서버로는 요청을 보내지 않게 합니다.
  - `docker compose ps`의 api 상태(`healthy`)는 readiness로 정합니다. 로컬에서 DB를 멈추면 liveness는 `200`, readiness는 `503`이었고 DB를 다시 켜자 `200`으로 돌아왔습니다.
- DB가 꺼져 있으면 요청은 커넥션을 5초까지만 기다리고 오류로 답합니다(`spring.datasource.hikari.connection-timeout`).
  - 기본값 30초에서는 DB를 끄고 200명이 동시에 요청하자, 기다리는 요청이 톰캣 스레드(최대 200개)를 모두 차지해 DB를 보지 않는 liveness도 29초 걸렸습니다. 5초에서는 3초였습니다.
  - 너무 짧으면 몰릴 때 멀쩡한 요청도 실패합니다. 글 10만 건·예보 73만 건(`docs/perf/seed.sql`)을 넣고 200명이 동시에 목록을 조회했을 때 가장 느린 응답이 3.5초여서 그보다 길게 잡았고, 5초에서 실패는 없었습니다. 노트북 한 대에서 잰 값입니다.
  - 남은 한계: 이미 DB로 보낸 쿼리에는 시간 제한이 없습니다. 예보 수집 중에 DB가 5초 넘게 끊기면 그때 저장하던 블록은 건너뛰고 다음 수집에서 채웁니다.

로컬 실행용 설정이라 DB 비밀번호가 `compose.yaml`에 적혀 있습니다. 운영 배포에는 그대로 쓰지 않습니다.

## 직접 실행 준비

빈 MySQL 데이터베이스만 준비하면 됩니다. 테이블은 서버가 뜰 때 Flyway가 만듭니다.

로컬 기본값은 아래와 같습니다.

```properties
DB_URL=jdbc:mysql://127.0.0.1:3306/badamoyeo?serverTimezone=Asia/Seoul&characterEncoding=UTF-8
DB_USERNAME=ssafy
DB_PASSWORD=ssafy
```

## 환경변수

필요한 값은 실행 환경에서 직접 설정합니다. 비밀값은 Git에 올리지 않습니다.

`JWT_SECRET`은 필수이며 32바이트 이상이어야 합니다. 없거나 짧으면 서버가 시작되지 않습니다.
아래 명령으로 만든 값을 저장해 두고 계속 사용하세요. 값이 바뀌면 이미 발급한 access token은 쓸 수 없습니다.

```bash
openssl rand -base64 48
```

```bash
DB_URL=...
DB_USERNAME=...
DB_PASSWORD=...
JWT_SECRET=...
OPENAPI_MARINE_SERVICE_KEY=...
CORS_ALLOWED_ORIGINS=http://localhost:5173
```

AI 기능을 사용할 경우 아래 값도 설정합니다. 설정하지 않아도 서버는 정상 실행되며, AI를 호출해야 하는 기능만 동작하지 않습니다.

- 챗봇과 장소별 AI 분석 API는 `503 Service Unavailable`을 반환합니다. 이미 저장된 분석은 그대로 조회됩니다.
- 메인 AI 추천은 새로 생성되지 않고 로그만 남습니다.

```bash
OPENAI_API_KEY=...
GMS_RESPONSES_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses
```

SSAFY에서 발급받은 GMS Key를 `OPENAI_API_KEY`에 설정합니다.
GMS는 OpenAI Chat Completions가 아니라 문서에 안내된 Responses API를 사용하므로
기본 요청 주소는 `https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses`입니다.
챗봇, 메인 추천, 상세 분석 모델은 모두 `gpt-5-mini`로 고정되어 있습니다.
AI 서버가 60초 안에 답하지 않으면 요청을 포기하고 `502`로 답합니다. `GMS_READ_TIMEOUT_SECONDS`로 바꿀 수 있습니다.
소셜 로그인 제공자는 10초, 공공 해양 API는 20초까지 기다립니다. 외부 호출이 끝없이 기다리면 요청 스레드가 묶여 다른 API도 응답하지 못하기 때문입니다.

OAuth를 사용할 경우 아래 값도 설정합니다.

```bash
GOOGLE_OAUTH_CLIENT_ID=...
GOOGLE_OAUTH_CLIENT_SECRET=...
KAKAO_OAUTH_CLIENT_ID=...
KAKAO_OAUTH_CLIENT_SECRET=...
NAVER_OAUTH_CLIENT_ID=...
NAVER_OAUTH_CLIENT_SECRET=...
```

가입·비밀번호 찾기 인증번호는 SMTP로 보냅니다. 값을 넣지 않으면 `localhost:1025`(Mailpit)로 보냅니다.
실제로 보내려면 메일 발송 서비스의 SMTP 값을 넣습니다. 보내는 주소의 도메인에 SPF·DKIM을 설정해야 스팸함으로 가지 않습니다.

```bash
MAIL_HOST=smtp.example.com
MAIL_PORT=587
MAIL_USERNAME=...
MAIL_PASSWORD=...
MAIL_SMTP_AUTH=true
MAIL_SMTP_STARTTLS=true
MAIL_FROM=no-reply@your-domain.example
```

운영 HTTPS 환경에서는 refresh token cookie 보안을 위해 아래 값을 권장합니다.

```bash
REFRESH_TOKEN_COOKIE_SECURE=true
```

## 실행

```bash
./gradlew bootRun
```

서버 기본 주소는 아래와 같습니다.

```text
http://localhost:8080
```

## 테스트

```bash
./gradlew test
```

API 테스트는 화면이 보내는 HTTP 요청부터 실제 MySQL 8.4까지 한 번에 확인합니다. 행 잠금, 유니크 키, 정렬 규칙처럼
실제 MySQL에서만 드러나는 문제도 함께 걸립니다. MySQL은 컨테이너(Testcontainers)로 띄우므로 Docker가 켜져 있어야 합니다.

PR을 올리거나 `main`에 push하면 GitHub Actions가 같은 명령으로 테스트를 실행합니다(`.github/workflows/test.yml`).

## DB 변경

스키마를 바꿀 때는 `src/main/resources/db/migration/`에 `V2__add_post_tag.sql`처럼 다음 번호의 파일을 더합니다. 이미 적용된 파일은 고치지 않습니다.
고치면 다음에 서버가 뜰 때 Flyway가 막습니다.

**왜 넣었나**: 전에는 새 DB용 `schema.sql`과 기존 DB용 변경 SQL 10개를 따로 두고 손으로 적용했습니다. 어떤 DB에 무엇을 적용했는지 기록이 없어,
하나를 빠뜨리면 그 컬럼을 쓰는 요청이 올 때에야 오류로 드러납니다. 지금은 적용한 번호를 DB의 `flyway_schema_history`에 남기고, 테스트와 배포가 같은 파일로 테이블을 만듭니다.

**전부터 쓰던 DB 넘겨받기**: 테이블은 있는데 Flyway 기록이 없으면 서버가 뜨지 않습니다. 변경을 빠뜨린 DB일 수 있어서입니다.
아래 [DB 문서](#db-문서)의 변경 SQL이 모두 적용됐는지 확인한 뒤, 한 번만 `FLYWAY_BASELINE_ON_MIGRATE=true`로 띄웁니다. 데이터는 그대로 두고 지금 상태를 1번으로 적습니다.
Docker로 띄울 때는 이 값을 `.env`에 적어야 컨테이너에 전달됩니다. 넘겨받은 뒤에는 지웁니다.

**한계**: 서버가 뜰 때 DB에 접속하므로, 이제 DB가 꺼져 있으면 서버도 뜨지 않습니다. 떠 있는 동안 DB가 끊기는 경우는 전과 같습니다.

## DB 문서

- `src/main/resources/db/migration/`: 스키마와 변경의 기준. 서버가 뜰 때 Flyway가 적용합니다.

아래 SQL은 Flyway를 넣기 전에 만든 DB를 지금 스키마로 맞출 때만 씁니다. 새 DB에는 쓰지 않습니다.

- `docs/ai-recommendations.sql`: 기존 DB에 AI 추천과 장소별 분석 표를 만드는 SQL
- `docs/simplify-ai-spot-analyses.sql`: 기존 DB의 장소별 분석 표에서 쓰지 않는 컬럼 네 개를 지우는 SQL. 그 컬럼이 있는 DB에만 적용
- `docs/ingestion-optimization.sql`: 기존 DB 보정용 SQL
- `docs/post-list-index.sql`: 기존 DB에 게시글 목록 인덱스를 추가하는 SQL
- `docs/access-token-version.sql`: 기존 DB에 토큰 버전 컬럼을 추가하는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/password-attempt-limit.sql`: 기존 DB에 비밀번호 시도 횟수 컬럼을 추가하는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/ai-recommendation-fingerprint.sql`: 기존 DB에 AI 추천의 입력 지문 컬럼을 추가하는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/refresh-token-hash.sql`: 기존 DB의 로그인 유지 토큰을 해시로 바꾸는 SQL. 이미 로그인한 사용자는 다시 로그인하지 않아도 됩니다. 예전 서버가 쓰는 컬럼을 지우므로 서버를 멈추고 적용한 뒤 새 버전을 띄웁니다
- `docs/email-verification-codes.sql`: 기존 DB에 이메일 인증번호 표를 만드는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/refresh-token-rotation.sql`: 기존 DB에 로그인 유지 토큰 회전 컬럼을 추가하는 SQL. 이미 로그인한 사용자는 다시 로그인하지 않아도 됩니다. 예전 서버가 모르는 필수 컬럼을 넣으므로 서버를 멈추고 적용한 뒤 새 버전을 띄웁니다
- `docs/perf/post-list-query.md`: 장소·게시글 목록 조회 측정 결과와 인덱스를 고른 이유

## Postman

Postman 컬렉션을 공유할 경우 `docs/postman/` 아래에 두는 것을 권장합니다.

권장 환경 변수:

```text
baseUrl=http://localhost:8080
accessToken=
spotId=76
postId=1
commentId=1
provider=google
```

컬렉션 또는 환경 파일에는 access token, refresh token, API key 같은 비밀값을 저장하지 않습니다.

## Git에 올리지 않는 파일

아래 파일은 로컬 실행 산출물이거나 비밀값을 포함할 수 있어 Git에 올리지 않습니다.

```text
build/
.gradle/
.idea/
uploads/
.env
.env.*
```

값을 비워 둔 `.env.example`만 예외로 올립니다.
