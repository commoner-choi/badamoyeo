# Badamoyeo API

> **Team project · Spring Boot backend**
>
> 바다모여는 해양 예보 데이터를 바탕으로 사용자가 활동 목적에 맞는 장소를 탐색하고, 예보·커뮤니티·즐겨찾기·AI 추천 기능을 이용할 수 있도록 만든 서비스입니다. 이 저장소는 팀 프로젝트의 백엔드 API 구현을 다룹니다.

## 프로젝트 연결

- 전체 팀 프로젝트 원본 (프론트엔드·백엔드·설계 문서): <https://lab.ssafy.com/pjy008008/pjn_final_d4_t05>
- 프론트엔드: <https://github.com/commoner-choi/bada-front>
- 백엔드: 이 저장소

프론트엔드 저장소는 서비스 전체 흐름을 확인하기 위한 팀 구성 요소입니다. 이 저장소에서는 Spring Boot 기반 API와 데이터 처리 구현에 집중합니다.

## 시스템 흐름

```mermaid
flowchart LR
    U[User] --> FE[Vue Frontend]
    FE -->|REST API / HttpOnly refresh cookie| BE[Spring Boot API\nthis repository]
    BE --> DB[(MySQL)]
    BE --> MARINE[Marine forecast public API]
    BE --> AI[SSAFY GMS\nOpenAI Responses API]
```

바다모여 서비스의 Spring Boot 백엔드 API입니다. 해양 예보 공공데이터를 수집하고, 대시보드/스팟/게시글/댓글/즐겨찾기/사용자 인증 API를 제공합니다.

## 기술 스택

- Java 21
- Spring Boot 4
- Spring Security
- MyBatis
- MySQL
- OpenAI Responses API (SSAFY GMS 경유, `RestClient`로 직접 호출)
- Gradle

## Docker로 실행

Docker만 있으면 API와 MySQL을 함께 띄울 수 있습니다. 테이블도 처음 실행할 때 자동으로 만들어집니다.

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
- `docs/schema.sql`은 DB가 비어 있을 때만 적용됩니다. 스키마가 바뀌면 `down -v`로 새로 만들거나 변경 SQL을 직접 적용합니다.
- 상태 확인 주소는 로그인 없이 열려 있고, 상태(`UP`/`DOWN`)만 알려 줍니다. 다른 관리 주소(`/actuator/env` 등)는 열지 않습니다.
  - `/actuator/health/liveness`: 프로세스만 봅니다. DB가 잠깐 끊겼다고 서버를 재시작하면 모든 서버가 함께 재시작을 반복하므로 DB는 보지 않습니다.
  - `/actuator/health/readiness`: DB 연결까지 봅니다. DB가 끊기면 `503`이 되어 그 서버로는 요청을 보내지 않게 합니다.
  - `docker compose ps`의 api 상태(`healthy`)는 readiness로 정합니다. 로컬에서 DB를 멈추면 liveness는 `200`, readiness는 `503`이었고 DB를 다시 켜자 `200`으로 돌아왔습니다.

로컬 실행용 설정이라 DB 비밀번호가 `compose.yaml`에 적혀 있습니다. 운영 배포에는 그대로 쓰지 않습니다.

## 직접 실행 준비

MySQL 데이터베이스를 준비한 뒤 `docs/schema.sql`을 실행해 테이블을 생성합니다.

```bash
mysql -u {user} -p {database} < docs/schema.sql
```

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

## AI 호출 구조

챗봇, 메인 추천, 상세 분석은 모두 `GmsResponsesClient` 하나로 GMS의 Responses API를 호출합니다.
AI 프레임워크 없이 Spring의 `RestClient`로 요청을 보내고 응답 JSON을 직접 해석합니다.

| 기능 | 사용하는 코드 | 응답을 받는 방식 |
|---|---|---|
| 챗봇 | `GmsAiChatbotService` | 일반 텍스트 또는 함수 호출(`function_call`) |
| 메인 추천 | `GmsAiRecommendationGenerator` | JSON 객체 |
| 상세 분석 | `GmsAiSpotAnalysisGenerator` | JSON 객체 |

GMS 호출이 실패하거나 응답이 비어 있거나 해석할 수 없으면 `502 Bad Gateway`로 처리합니다.
호출마다 모델, 응답 ID, 입력·출력 토큰 수를 로그로 남깁니다.

## AI 챗봇

로그인하지 않아도 호출할 수 있습니다. 질문마다 유료 AI를 부르므로 한 사람이 1분에 보낼 수 있는 질문을 10개로
제한합니다(`app.ai.chat.limit-per-minute`). 로그인했으면 사용자로, 아니면 IP로 세며, 넘으면 AI를 부르지 않고
`429`와 `Retry-After`(초)를 돌려줍니다. 분 단위로 끊어 세면 경계에서 두 배가 몰릴 수 있어 최근 1분의 요청 시각을
기억하는 슬라이딩 윈도로 셉니다. 서버 한 대의 메모리에 두므로 서버를 늘리면 한도도 대수만큼 늘어납니다. 프록시 뒤에 둘 때는
`server.forward-headers-strategy=native`를 켜야 프록시 주소가 아닌 실제 접속 IP로 셉니다.

```http
POST /ai/chat-completions
Content-Type: application/json

{
  "message": "이번 주말에 서핑하기 좋은 조건을 알려줘"
}
```

응답:

```json
{
  "content": "서핑 장소를 고를 때는 파고, 풍속, 수온을 함께 확인하세요.",
  "createdAt": "2026-06-22T12:00:00Z"
}
```

챗봇은 아래 순서로 답합니다.

1. 해양 레저와 관련 없는 질문은 키워드로 걸러 AI를 호출하지 않고 안내 문구를 반환합니다.
2. 질문과 함께 `searchMarineSpots` 함수 정의를 AI에 보냅니다.
3. AI가 함수 호출을 요청하면 서버가 그 인자로 `spots`와 `marine_forecasts`를 조회합니다. 날짜가 없으면 오늘과 가장 가까운 예보를 찾습니다.
4. 조회 결과는 AI에 다시 보내지 않고 서버가 정해진 형식의 문장으로 만듭니다. 장소는 최대 2곳이며, 장소명·시간대·종합지수·지표는 DB 값으로 채웁니다.
5. 함수 호출이 없으면 AI가 쓴 답변을 500자 이내로 잘라 반환합니다. 준비물·안전수칙 같은 일반 질문이 여기에 해당합니다.

함수를 부를지는 AI가 정하지만 실행은 서버가 하며, 등록하지 않은 함수 이름은 `502`로 거부합니다.

## 메인 AI 장소 추천

해양 예보 스케줄 수집이 성공하면 각 `체험 종류 + 예보 날짜` 조합별 후보 장소를
AI가 평가해 최대 6곳을 저장합니다.
장소별 해당 날짜의 오전·오후·일 예보 전체를 함께 전달해 하루 조건을 종합 평가합니다.
AI 호출이나 결과 검증이 실패하면 기존 추천은 유지됩니다.
예보는 하루 네 번 다시 받으므로, 추천의 근거(후보 장소와 시간대별 종합 지수)가 바뀐 체험·예보일 조합만
AI를 다시 호출합니다. 근거를 SHA-256으로 줄여 추천과 함께 저장하고 비교합니다. 파고 같은 수치만 조금 바뀐 경우는
다시 만들지 않아 AI 사용료를 아낍니다. 전에는 추천이 없는 조합만 만들어, 예보가 "매우나쁨"으로 바뀐 장소가
예전 이유와 함께 1위로 남았습니다. 기존 DB에는 `docs/ai-recommendation-fingerprint.sql`을 적용합니다.
추천 모델은 크레딧 절약을 위해 `gpt-5-mini`로 고정되어 있습니다.

기존 DB에는 먼저 아래 마이그레이션을 적용합니다.

```bash
mysql -u {user} -p {database} < docs/ai-recommendations.sql
```

AI 추천은 기존 카드 조회 API에 `sort=ai`를 전달해 조회합니다.

```http
GET /dashboard?experience=surfing&targetDate=2026-06-23&sort=ai&limit=6
```

기존 카드 필드는 그대로 반환되며, AI 정렬일 때 각 카드에 `aiReason`이 추가됩니다.
조회 과정에서는 저장된 추천을 사용하므로 AI 크레딧이 소비되지 않습니다.

## 장소별 전체 시간대 예보

장소 목록, 대시보드 카드, 즐겨찾기 장소 목록, 장소 상세 응답에는 선택 날짜의
모든 시간대 예보가 `forecasts` 배열로 포함됩니다.
장소 상세 조회에서는 저장된 최신 AI 분석이 있는 예보에만 `aiAnalysis`를 포함합니다.
저장된 분석이 없거나 원본 예보가 갱신된 경우에는 상세 조회 속도를 위해 `aiAnalysis`를 `null`로 반환합니다.

```json
{
  "spotId": 247,
  "spotName": "중문색달해수욕장",
  "forecastDate": "2026-06-17",
  "forecasts": [
    {
      "forecastId": 3025,
      "timeSlot": "오전",
      "totalIndex": "보통",
      "metrics": {}
    },
    {
      "forecastId": 3028,
      "timeSlot": "오후",
      "totalIndex": "보통",
      "metrics": {}
    }
  ]
}
```

예보 관련 값은 중복 없이 `forecasts` 배열 안에서 시간대별로 제공합니다.

지도 마커와 즐겨찾기 장소 목록은 프런트에서 선택한 시간대만 조회할 수 있습니다.

```http
GET /dashboard/markers?experience=seaTravel&targetDate=2026-06-23&timeSlot=오전
GET /users/me/favorite-spots?targetDate=2026-06-23&timeSlot=오후&page=1&pageSize=20
```

`timeSlot` 허용값은 `오전`, `오후`, `일`이며 생략하면 해당 날짜의 전체 시간대 예보를 반환합니다.

## 상세페이지 AI 분석

장소·예보 하나를 `gpt-5-mini`로 분석해 DB에 저장하는 API입니다. 지금 화면(`bada-front`)은 이 API를 부르지 않습니다.
같은 예보가 다시 요청되면 저장된 결과를 반환하며, 해당 예보 행의 `updated_at`이 변경된 경우에만 다시 생성합니다.
예보가 갱신된 직후 여러 사람이 같은 장소를 동시에 열면 모두 캐시가 비어 있어 AI를 따로 부르게 됩니다(cache stampede).
그래서 지금 만들고 있는 분석을 예보별로 기억해, 뒤 요청은 AI를 다시 부르지 않고 앞 요청의 결과를 기다립니다(single-flight).
AI가 실패하면 기다리던 요청도 같은 오류를 받고, 실패는 남기지 않아 다음 요청이 다시 부릅니다. 서버 한 대 안에서만 막습니다.
로그인하지 않아도 부를 수 있으므로 한 사람이 1분에 새로 만들 수 있는 분석을 10개로 제한합니다(`app.ai.analysis.limit-per-minute`).
세는 방법은 챗봇과 같고, 저장된 분석을 읽거나 만들고 있는 분석을 기다리는 요청은 AI를 부르지 않으므로 세지 않습니다.
AI 입력에는 정제된 `metrics`, 종합지수, 날씨, 물때만 사용하고 `rawData`는 제외합니다.

```http
GET /spots/{spotId}/ai-analysis
GET /spots/{spotId}/ai-analysis?targetDate=2026-06-23
```

AI 분석 API 응답에는 `recommended`와 1문장으로 작성된 `recommendationReason`이 포함됩니다.
이후 상세 조회에서는 저장된 최신 분석만 각 시간대 `aiAnalysis`에 포함됩니다.

## 테스트

```bash
./gradlew test
```

게시글 목록 쿼리 테스트는 MySQL 8.4 컨테이너(Testcontainers)에서 실행되므로 Docker가 켜져 있어야 합니다.

PR을 올리거나 `main`에 push하면 GitHub Actions가 같은 명령으로 테스트를 실행합니다(`.github/workflows/test.yml`).

## 인증 방식

로그인과 회원가입 응답 body에는 `accessToken`이 내려갑니다. 프론트엔드는 이후 요청에 아래 헤더를 보냅니다.

```http
Authorization: Bearer {accessToken}
```

`refreshToken`은 JSON body에 노출하지 않고 `HttpOnly` cookie로 전달합니다. refresh/logout 요청은 cookie를 사용하므로 프론트엔드에서 credentials 설정이 필요합니다.

```js
fetch("/auth/refresh", {
  method: "POST",
  credentials: "include"
});
```

액세스 토큰에는 사용자의 토큰 버전(`ver`)이 들어 있습니다. 서버는 요청마다 사용자 한 줄을 PK로 읽어
탈퇴했거나 토큰 버전이 바뀐 사용자의 토큰을 401로 막습니다. 비밀번호를 바꾸면 버전이 올라가
다른 기기에서 쓰던 액세스 토큰이 만료 시간을 기다리지 않고 바로 막힙니다.

로그인, 비밀번호 변경, 탈퇴에서 비밀번호를 틀린 횟수는 계정마다 함께 셉니다. 연속으로 5번 틀리면
15분 동안 맞는 비밀번호도 `429`로 막습니다. 동시에 보낸 요청이 한도를 넘지 못하게 비밀번호를 비교하기 전에
시도를 먼저 세고, 틀린 요청의 롤백에 휩쓸리지 않게 별도 트랜잭션(`REQUIRES_NEW`)으로 기록합니다.
이 기록은 바깥 트랜잭션을 열기 전에 끝냅니다. 안에서 하면 요청 하나가 DB 커넥션을 두 개 쥐어, 풀 크기(기본 10)만큼 동시에
로그인할 때 서로 두 번째 커넥션을 기다리며 멈춥니다. 커넥션이 하나뿐인 풀에서도 끝나는지 `SingleConnectionAuthApiTest`로 확인합니다.

로그인 유지 토큰(`refreshToken`)은 DB에 원문 대신 SHA-256 해시(`token_hash`)만 저장합니다. DB 백업이나 조회 결과가
새어도 그 값으로는 로그인을 이어 갈 수 없습니다. 토큰이 48바이트 난수라 추측할 수 없으므로 비밀번호처럼 느린 해시는 쓰지 않고,
같은 입력이면 같은 값이 나와 인덱스로 바로 찾습니다. 만료되었거나 로그아웃·비밀번호 변경으로 끊긴 토큰은 매일 04:40(KST)에
1,000건씩 나눠 지웁니다.

### 로그인 유지 토큰 회전과 재사용 감지

전에는 로그인할 때 받은 로그인 유지 토큰을 14일 동안 그대로 썼습니다. 쿠키가 새어 나가면 훔친 사람도 14일 동안
로그인을 이어 갈 수 있었고, 서버는 그 사실을 알 수 없었습니다. 이제 `/auth/refresh`를 부를 때마다 새 토큰을 주고(회전),
이미 바꾼 토큰이 다시 오면 누군가 복사해 쓰는 것으로 봅니다(재사용 감지).

- 한 번의 로그인에서 이어진 토큰은 같은 `family_id`를 가집니다. 재사용을 감지하면 그 가족을 모두 끊고 토큰 버전을 올려
  이미 준 액세스 토큰도 막습니다. 진짜 사용자와 훔친 사람 중 누가 보냈는지 서버는 알 수 없기 때문입니다.
  다른 기기의 로그인은 끊지 않습니다(액세스 토큰만 한 번 조용히 다시 받습니다).
- 같은 쿠키를 쓰는 탭 여러 개가 거의 동시에 갱신하면 늦은 쪽은 이미 바뀐 토큰을 보냅니다. 바꾼 뒤 30초 안에 온 예전 토큰은
  다른 탭으로 보고 액세스 토큰만 줍니다(새 쿠키는 먼저 바꾼 요청의 응답이 브라우저에 넣습니다). 같은 토큰으로 동시에
  들어온 요청은 행 잠금(`SELECT … FOR UPDATE`)으로 차례로 보므로 새 토큰은 하나만 생깁니다.
- 재사용으로 끊은 것은 오류 응답(`401`)과 함께 확정되어야 하므로 이 예외로는 트랜잭션을 롤백하지 않습니다(`noRollbackFor`).
- 갱신해도 만료일과 로그인 시각은 처음 로그인을 따릅니다. 만료일을 늘리면 계속 쓰는 한 영원히 로그인되고,
  로그인 시각이 바뀌면 소셜 계정 탈퇴의 "로그인한 지 10분" 확인이 풀립니다.
- 로그아웃하면 그 가족을 모두 끊어, 예전에 바꾼 토큰이 남아 경보를 울리지 않게 합니다.
- 브라우저에서 확인: 같은 쿠키로 갱신 3건을 동시에 보내면 모두 `200`이고 새 토큰은 1개였습니다. 유예가 지난 뒤에도 브라우저는
  바뀐 쿠키로 갱신했습니다. 재사용을 만들면 화면에 "보안을 위해 로그아웃했습니다"가 뜨고 그 로그인만 끊겼습니다.

남은 한계: 새 쿠키를 담은 응답이 중간에 끊겨 브라우저가 받지 못하면, 30초 뒤 예전 쿠키로 갱신할 때 재사용으로 보고 다시 로그인하게 합니다.
훔친 사람이 진짜 사용자보다 먼저 갱신하면, 진짜 사용자가 다음에 갱신할 때까지(액세스 토큰 30분 안) 훔친 사람이 로그인을 이어 갑니다.

탈퇴는 되돌릴 수 없으므로 본인 확인을 한 번 더 합니다. 이메일 계정은 비밀번호를 받고, 비밀번호가 없는 소셜 계정은
로그인한 지 10분 안에만 탈퇴할 수 있습니다(지나면 `403`, "다시 로그인한 뒤 탈퇴해 주세요"). 이를 위해 액세스 토큰에
실제로 로그인한 시각(`auth_time`, OIDC와 같은 이름)을 넣습니다. 토큰 갱신은 로그인이 아니므로 갱신한 토큰도 처음 로그인한
시각을 이어받습니다. `401`이 아니라 `403`인 것은 화면이 `401`을 받으면 토큰을 갱신해 다시 보내기 때문입니다.

### 이메일 인증번호 (가입·비밀번호 찾기)

전에는 이메일을 확인하지 않고 가입시켜, 남의 이메일로 먼저 가입하면 진짜 주인은 그 이메일로 가입도 소셜 로그인도 할 수 없었습니다.
비밀번호를 잊으면 계정을 되찾을 방법도 없었습니다. 둘 다 이메일로 받은 6자리 인증번호로 해결하고, 같은 장치를 함께 씁니다.

| 요청 | 하는 일 |
| --- | --- |
| `POST /auth/signup/code` `{email}` | 가입 인증번호를 보냅니다. 이미 가입한 이메일이면 `409` |
| `POST /auth/signup` `{email, password, nickname, verificationCode}` | 인증번호가 맞아야 가입됩니다 |
| `POST /auth/password-reset/code` `{email}` | 이메일 계정이면 인증번호를, 소셜 계정이면 "소셜 로그인을 쓰세요" 안내를 보냅니다. 가입하지 않은 이메일에는 보내지 않습니다. 응답은 언제나 `204`입니다 |
| `POST /auth/password-reset` `{email, verificationCode, newPassword, newPasswordConfirm}` | 비밀번호를 바꾸고 로그인 응답(액세스 토큰 + 로그인 유지 쿠키)을 줍니다 |

- **링크가 아니라 번호인 이유**: 번호는 요청한 화면에 직접 넣어야 합니다. 남이 내 이메일로 요청한 메일을 실수로 눌러 그 사람의 가입이나 비밀번호 변경을 완료해 주는 일이 없고, 메일 앱 안의 브라우저로 열려 로그인이 엉뚱한 곳에 남는 일도 없습니다.
- **저장**: `email_verification_codes`에 번호 원문이 아니라 `SHA-256(용도:이메일:번호)`만 둡니다. 번호는 10분 뒤 만료되고, 새로 받으면 예전 번호는 무효가 되며, 쓰였거나 만료된 번호는 매일 04:50(KST)에 지웁니다. 번호가 백만 가지뿐이라 해시만으로는 숨기기 어렵습니다. 실제 방어는 아래의 만료와 시도 횟수입니다.
- **맞히기 막기**: 한 번호에 5번까지만 입력할 수 있습니다. 번호 줄을 `SELECT … FOR UPDATE`로 잠근 채 한도를 보고 틀렸을 때만 횟수를 올리므로, 여러 번호를 한꺼번에 보내도 5번을 넘지 못하고 맞는 번호를 두 번 누른 것은 틀린 것으로 세지 않습니다. 별도 트랜잭션으로 커밋해 요청이 실패해도 횟수가 남습니다. 번호 하나로 맞힐 확률은 20만분의 1이고, 번호를 새로 받아도 이메일마다 1시간에 5번이라 1시간에 25번(4만분의 1)까지만 시도할 수 있습니다.
- **한 번만 쓰기**: 쓴 것으로 표시하는 `UPDATE … WHERE used_at IS NULL`이 1을 돌려준 요청만 통과합니다. 같은 번호로 비밀번호 변경을 8개 동시에 보내도 하나만 성공하는지 테스트합니다(가입은 이메일 UNIQUE 키도 함께 막습니다).
- **가입한 주소로만 보내기**: 번호는 입력한 주소가 아니라 찾은 계정에 저장된 이메일로 보냅니다. MySQL의 기본 정렬 규칙은 악센트를 무시해 `vicţim@…`으로도 `victim@…` 계정을 찾는데, 메일 서버에는 서로 다른 주소라 남의 번호를 받을 수 있었습니다. 새로 받는 이메일은 ASCII 글자만 허용합니다.
- **메일 폭탄 막기**: 이메일마다 1분에 1번·1시간에 5번, IP마다 1시간에 30번까지 받습니다. 넘으면 `429`와 `Retry-After`를 줍니다. 화면은 다른 주소에서 뜨므로 CORS에서 `Retry-After`를 읽을 수 있게 열어 두었습니다.
- **가입 여부 숨기기**: 비밀번호 찾기는 가입 여부와 상관없이 같은 응답·같은 한도입니다. 메일은 커밋 뒤 별도 스레드에서 보내므로 응답 시간으로도 드러나지 않습니다. 가입 화면은 원래 "이미 가입된 이메일"을 알려 주므로 가입 인증번호 요청만 `409`를 줍니다.
- **비밀번호를 바꾸면**: 틀린 횟수와 잠금을 풀고, 다른 기기의 로그인을 모두 끊은 뒤 이 기기에만 새 토큰을 줍니다. 비밀번호를 도둑맞은 사람도 이 기능을 쓰기 때문입니다.
- 이미 가입한 사용자는 아무것도 하지 않아도 됩니다. 새로 가입할 때만 인증번호가 필요합니다.

남은 한계: 메일 발송이 실패하면 로그만 남고 다시 보내지 않습니다(사용자가 1분 뒤 다시 받습니다). 요청 한도는 서버 메모리에 있어 서버가 여러 대면 서버마다 따로 셉니다. 프록시 뒤에 둘 때는 AI 챗봇과 같이 `server.forward-headers-strategy=native`를 켜야 IP 한도가 프록시 하나가 아니라 사용자마다 걸립니다. 인증번호 원문은 메일 본문에 있으므로 메일 계정이 털리면 막을 수 없습니다.

## 해양 예보 수집

아래 6개 경험치 데이터를 공공 API에서 수집합니다.

- `seaTravel`
- `swimming`
- `mudflat`
- `scuba`
- `fishing`
- `surfing`

서버 시작 시 수집이 실행되도록 설정되어 있습니다.

```properties
openapi.marine.ingestion.enabled=true
openapi.marine.ingestion.run-on-startup=true
```

시작할 때의 수집은 별도 스레드에서 합니다. 전에는 서버 시작을 알리는 이벤트 안에서 수집이 끝나기를 기다려, 공공 API가 느리면
그동안 `/actuator/health/readiness`가 `503`이었습니다. 그 뒤에는 하루 네 번(03:10·09:10·15:10·21:10 KST) 다시 받습니다.

공공 API 수집은 256건 블록에서 시작합니다. 실패한 블록은 반으로 나눠 다시 받고, 또 실패한 절반만 더 나눕니다. 블록 하나를 다 받으면(나눈 조각까지) 바로 저장하고 다음 블록으로 넘어가므로, 뒤쪽 블록이 실패해도 앞에서 저장한 예보는 남습니다. 블록 크기를 2의 거듭제곱으로 유지해 `(pageNo, numOfRows)` 정렬을 보장합니다.

실패는 일시 오류, 과대 요청, 호출량 제한, 영구 오류로 분류합니다. 호출량 제한이면 `Retry-After`만큼(길어도 8초) 기다렸다 최대 3번까지 시도하고, 요청을 더 늘리는 분할은 하지 않습니다. "데이터 없음"(결과코드 `03`)은 실패가 아니라 예보가 아직 없는 날로 봅니다. 복구할 수 없는 범위는 `FailedRange`로 남기며, 카테고리별 요청 예산을 초과하면 수집을 중단합니다. 블록 크기는 분할 후 절반으로 줄고, 끝까지 잘 받은 블록이 네 번 이어지면 두 배로 회복합니다.

관리자 수동 수집 API:

```http
POST /admin/ingest/marine-forecasts
```

`ADMIN` 권한이 있어야 합니다. 권한을 주는 화면이나 API는 없어 DB에서 직접 바꾸고 다시 로그인합니다(권한은 액세스 토큰에 들어 있습니다).

```sql
UPDATE users SET role = 'ADMIN' WHERE email = '{email}';
```

## 게시글 목록 응답

장소 화면은 글을 펼친 피드로 보여 주므로, 목록 응답에 본문 전체(`content`)와 사진 전부(`imageUrls`)를 담습니다.
전에는 목록에 앞 120자와 첫 사진만 있어 화면이 글마다 상세를 다시 불렀습니다(글 50개면 요청 51개).
사진은 그 페이지 글들의 id로 한 번에 읽습니다(`PostListAssembler`, `WHERE post_id IN (...)`). 그래서 목록 한 페이지는 쿼리 3개(글, 개수, 사진)로 끝납니다.
미리보기가 필요한 화면을 위해 `contentPreview`와 `thumbnailUrl`도 그대로 둡니다.

장소별 글 목록과 내 글 목록은 응답의 `nextCursor`를 다음 요청의 `cursor`로 보내면 이어서 받습니다(`cursor`가 있으면 `page`는 무시).
쪽 번호로 이어 받으면 그 사이 새 글이 올라올 때 받은 글이 또 오고, 글이 지워지면 한 글을 건너뛰며, 뒤로 갈수록 느려지기 때문입니다.
측정과 실행 계획은 `docs/perf/post-list-query.md`의 "이어 받기"에 있습니다.

## 업로드 파일 정리

`/uploads`는 로그인 없이 열리므로 쓰이지 않는 사진을 남기지 않습니다.

- 글을 지우거나 고쳐서 뺀 사진, 바꾸기 전 프로필 사진은 DB 변경이 확정된 뒤 파일을 지웁니다. 다른 글이나 프로필에도 쓰인 사진은 남깁니다.
- 글을 쓰다 그만둬 어디에도 붙지 않은 사진은 매일 04:30(KST)에 지웁니다. 글쓰기 화면을 열어 둔 사람의 사진을 지우지 않게 올린 지 하루가 지난 파일만 봅니다.
- 글 하나의 사진(5MB × 5장)을 한 요청에 올리므로 요청 한도는 26MB입니다.
- 글 사진과 프로필 사진에는 이 서버에 올린 사진만 붙일 수 있습니다. 다른 사이트 주소를 받으면 글을 본 사람의 접속이
  그 사이트로 가는 추적 이미지를 심을 수 있기 때문입니다. 절대 주소로 보내도 `/uploads/posts/…` 한 가지 모양으로 저장해,
  같은 사진이 두 가지 주소로 나뉘지 않습니다. 소셜 로그인 프로필 사진은 가입할 때 받은 주소를 그대로 씁니다.

### 올린 사진을 다시 그려 저장 (`ImageSanitizer`)

전에는 올린 파일을 그대로 저장했습니다. 휴대폰 사진의 EXIF에는 찍은 위치(GPS)가 들어 있어, 글 사진을 내려받으면 누구나
그 사람이 어디 있었는지 알 수 있었습니다(집에서 찍은 프로필 사진이면 집 위치). 파일 이름과 브라우저가 알려 준 형식만 보고 받아,
사진이 아닌 파일도 저장됐습니다.

- **내용으로 확인**: 앞 바이트(매직 넘버)로 JPEG·PNG·GIF·WebP를 가리고, 실제로 풀리는지 봅니다. 확장자도 파일 이름이 아니라 내용으로 정합니다.
- **다시 그리기**: JPEG·PNG·WebP는 픽셀만 새 그림에 옮겨 저장합니다. EXIF·주석 같은 메타데이터가 모두 빠집니다. JPEG는 품질 0.85, PNG는 그대로 PNG(글자가 있는 캡처가 뭉개지지 않게), WebP는 JPEG로 저장합니다(투명하면 PNG).
- **방향**: 휴대폰은 세로 사진도 가로로 저장하고 "90도 돌려 보라"(EXIF 방향)고만 적습니다. EXIF를 지우면 사진이 눕기 때문에 그 방향대로 미리 돌려 저장합니다.
- **크기**: 긴 변을 2048px로 줄입니다. 12메가픽셀 사진 한 장을 처리하는 데 약 170ms가 걸렸습니다(측정).
- **압축 폭탄 막기**: 작은 파일이라도 머리말에 2만×2만이라고 적으면 풀 때 1.6GB를 씁니다. 픽셀을 풀기 전에 머리말의 가로·세로만 읽고 4천만 화소가 넘으면 거절합니다. 아주 큰 사진은 건너뛰며 읽어(subsampling) 메모리를 줄입니다.
- **동시에 2장**: 사진 한 장을 풀면 많게는 60MB 남짓 쓰므로, 동시에 푸는 사진 수를 세마포어로 2장까지 묶습니다. 10초 안에 차례가 오지 않으면 `503`입니다.
- JDK만으로는 WebP를 읽지 못하고 CMYK JPEG 같은 사진에서 실패해 TwelveMonkeys ImageIO 플러그인을 씁니다.

남은 한계: GIF는 다시 그리면 움직임이 사라져 내용만 확인하고 그대로 저장합니다(GIF에는 위치 정보를 넣는 표준 자리가 없지만 주석은 남습니다).
이미 저장된 사진은 바꾸지 않았습니다. 세마포어는 서버 한 대 안에서만 셉니다.

## DB 문서

- `docs/schema.sql`: 신규 DB 생성용 스키마
- `docs/ingestion-optimization.sql`: 기존 DB 보정용 SQL
- `docs/post-list-index.sql`: 기존 DB에 게시글 목록 인덱스를 추가하는 SQL
- `docs/access-token-version.sql`: 기존 DB에 토큰 버전 컬럼을 추가하는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/password-attempt-limit.sql`: 기존 DB에 비밀번호 시도 횟수 컬럼을 추가하는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/ai-recommendation-fingerprint.sql`: 기존 DB에 AI 추천의 입력 지문 컬럼을 추가하는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/refresh-token-hash.sql`: 기존 DB의 로그인 유지 토큰을 해시로 바꾸는 SQL. 이미 로그인한 사용자는 다시 로그인하지 않아도 됩니다 (이 기능을 배포하기 전에 한 번 적용)
- `docs/email-verification-codes.sql`: 기존 DB에 이메일 인증번호 표를 만드는 SQL (이 기능을 배포하기 전에 한 번 적용)
- `docs/refresh-token-rotation.sql`: 기존 DB에 로그인 유지 토큰 회전 컬럼을 추가하는 SQL. 이미 로그인한 사용자는 다시 로그인하지 않아도 됩니다 (이 기능을 배포하기 전에 한 번 적용)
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
