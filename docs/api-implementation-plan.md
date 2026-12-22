# Badamoyeo API Implementation Notes

## Current foundation

- Spring Boot 4 + MyBatis project configuration
- MySQL datasource properties using `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`
- JWT access token authentication with persisted refresh tokens
- Refresh token delivery through `HttpOnly` cookies
- CORS credentials support for the frontend origin
- Public Open API ingestion for six marine experiences
- Dashboard, spot, post, comment, favorite, and user profile APIs

## Base URL

The server exposes endpoints from the root path without a global context path or an `/api` prefix.

## Auth convention

`accessToken` is returned in the JSON response body and should be sent by the frontend as:

```http
Authorization: Bearer {accessToken}
```

`refreshToken` is not exposed in JSON responses. It is stored in an `HttpOnly` cookie:

```http
Set-Cookie: refreshToken=...; HttpOnly; SameSite=Lax; Path=/auth
```

Frontend requests that rely on the refresh token cookie must include credentials:

```js
fetch("/auth/refresh", {
  method: "POST",
  credentials: "include"
});
```

For axios:

```js
axios.post("/auth/refresh", {}, { withCredentials: true });
```

## Auth endpoints

- `POST /auth/signup/code`
  - Emails a 6-digit code. Returns `409` if the email is already registered
- `POST /auth/signup`
  - Requires `verificationCode` from the email
  - Response body: `accessToken`, `user`
  - Response cookie: `refreshToken`
- `POST /auth/login`
  - Response body: `accessToken`, `user`
  - Response cookie: `refreshToken`
- `POST /auth/refresh`
  - Reads `refreshToken` from cookie, with body fallback for compatibility
  - Response body: `accessToken`, `user`
- `POST /auth/logout`
  - Reads `refreshToken` from cookie, with body fallback for compatibility
  - Revokes the refresh token and expires the cookie
  - Does not require a valid access token
- `POST /auth/password-reset/code`
  - Always returns `204`, so the response does not reveal whether the email is registered
- `POST /auth/password-reset`
  - Changes the password, revokes other logins, and returns the same response as login
- `GET /auth/oauth/{provider}`
  - Supported providers: `google`, `kakao`, `naver`
- `GET /auth/oauth/{provider}/callback`
  - Issues service tokens
  - Redirects to the configured frontend OAuth success URL
  - Sends `refreshToken` through an `HttpOnly` cookie, not a URL query parameter
  - On failure, redirects to the same URL with `error=cancelled`, `error=email_exists`, or `error=failed`

## Security and deployment settings

Required or recommended environment variables:

```bash
OPENAPI_MARINE_SERVICE_KEY=...
JWT_SECRET=...
CORS_ALLOWED_ORIGINS=https://your-frontend-domain.com
REFRESH_TOKEN_COOKIE_SECURE=true
```

`REFRESH_TOKEN_COOKIE_SECURE=true` should be used in HTTPS production environments.

Admin ingestion endpoints are protected with `ROLE_ADMIN`:

```http
POST /admin/ingest/marine-forecasts
```

The role is read from the user row on every request, not from the access token, so granting or revoking `ADMIN` takes effect immediately.
It returns `409` while another ingestion (scheduled or manual) is running, and refreshes AI recommendations in the background after responding.

Scheduled ingestion, startup ingestion, and the admin endpoint share one job (`MarineForecastIngestionJob`), so they never overlap on one server.

## Marine experience APIs

Implemented dashboard APIs:

- `GET /dashboard/markers`
- `GET /dashboard`

Implemented spot APIs:

- `GET /spots`
- `GET /spots/search-summary`
- `GET /spots/{spotId}`
- `POST /spots/{spotId}/favorite`
- `DELETE /spots/{spotId}/favorite`

Implemented AI APIs (no login required, 10 requests per minute per person):

- `POST /ai/chat-completions`: chatbot
- `GET /spots/{spotId}/ai-analysis`: one-sentence reason for one forecast. Accepts optional `targetDate` and `timeSlot`.
  `recommended` is decided by the server from the total index, not by the AI

Experience values:

- `seaTravel`
- `swimming`
- `mudflat`
- `scuba`
- `fishing`
- `surfing`

Sort values:

- `index`
- `community`
- `nearby`
- `ai`: stored AI recommendations only. The list is empty when no spot is worth recommending that day

`GET /dashboard` and `GET /spots` accept an optional `timeSlot` (`오전`, `오후`, `일`) that decides which forecast ranks the spots.
If it is omitted, today uses the current half of the day. Spots without that slot are still listed.

`keyword` matches both the spot name and the region.

## Community APIs

Implemented post APIs:

- `GET /posts`
- `GET /spots/{spotId}/posts`
- `POST /spots/{spotId}/posts`
- `GET /posts/{postId}`
- `PATCH /posts/{postId}`
- `DELETE /posts/{postId}`
- `POST /posts/images`
- `POST /posts/{postId}/likes`
- `DELETE /posts/{postId}/likes`

Post image policy:

- File extensions: `jpg`, `jpeg`, `png`, `gif`, `webp`
- File content types: JPEG, PNG, GIF, WebP
- Max file size: `app.upload.max-file-size-bytes`, default 5 MB
- Max request size: `spring.servlet.multipart.max-request-size`, default 26 MB (five 5 MB images in one request)
- Max image count per post: `app.post.max-image-count`, default 5

Implemented comment APIs:

- `GET /posts/{postId}/comments`
- `POST /posts/{postId}/comments`
- `PATCH /comments/{commentId}`
- `DELETE /comments/{commentId}`

`POST /posts/{postId}/comments` returns the created comment in the same shape as the list API.

Length limits match the screen: post title 200, post content 2000, comment 1000, nickname 40 characters.

Comment deletion is soft-delete based. Deleted comments remain in the tree with `status = DELETED` and placeholder content, so child replies can remain visible.

## User APIs

Implemented user APIs:

- `GET /users/me`
- `PATCH /users/me`
- `POST /users/me/image`
- `PATCH /users/me/password`
- `GET /users/me/posts`
- `GET /users/me/favorite-spots`
- `DELETE /users/me`

`DELETE /users/me` erases the account's personal data, posts, comments, likes, favorites, and uploaded image files.
Post and comment rows stay with empty content because other users' comments and replies refer to them.

`PATCH /users/me/password` requires `currentPassword`, so someone holding an unlocked device cannot take over the account.
It revokes every refresh token of the user and returns a new access token and refresh token cookie to the device that made the change.
It also raises the user's token version, so access tokens held by other devices are rejected with `401` right away.
Access tokens issued before withdrawal are rejected the same way, because every request checks the user row.

`GET /users/me/favorite-spots` supports:

- `page`
- `pageSize`
- `targetDate`

If `targetDate` is omitted, the API uses the current server date.

## Error responses

Errors are returned as `{"message": "..."}`. The screen shows `message` as is, so it is written in Korean for users.
Requests without a login return `401`, and requests without the required role return `403`. The cause of a `5xx` is written only to the server log.
