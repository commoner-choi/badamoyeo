-- 로그인 유지 토큰(refresh token)을 원문 대신 SHA-256 해시로 저장하도록 기존 DB 를 바꾼다.
-- 이미 발급한 토큰도 같은 해시로 바꾸므로 사용자는 다시 로그인하지 않아도 된다.
-- MySQL SHA2(token, 256) 은 서버(AuthService.hash)와 같은 소문자 hex 를 돌려준다(RefreshTokenStorageApiTest 가 확인한다).
ALTER TABLE refresh_tokens ADD COLUMN token_hash char(64) NULL AFTER user_id;
UPDATE refresh_tokens SET token_hash = SHA2(token, 256);
ALTER TABLE refresh_tokens
	MODIFY token_hash char(64) NOT NULL,
	ADD UNIQUE KEY uk_refresh_tokens_token_hash (token_hash),
	DROP INDEX uk_refresh_tokens_token,
	DROP COLUMN token;
