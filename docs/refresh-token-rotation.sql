-- 로그인 유지 토큰 회전(갱신할 때마다 새 토큰)과 재사용 감지에 필요한 컬럼을 기존 DB 에 넣는다(이 기능을 배포하기 전에 한 번 적용).
-- 이미 로그인한 사용자는 다시 로그인하지 않아도 된다. 기존 토큰은 각자 가족 하나가 되고, 로그인 시각은 발급 시각으로 둔다.
ALTER TABLE refresh_tokens
	ADD COLUMN family_id char(36) DEFAULT NULL AFTER token_hash,
	ADD COLUMN authenticated_at datetime DEFAULT NULL AFTER family_id,
	ADD COLUMN rotated_at datetime DEFAULT NULL AFTER revoked;

UPDATE refresh_tokens
SET family_id = UUID(),
	authenticated_at = created_at
WHERE family_id IS NULL;

ALTER TABLE refresh_tokens
	MODIFY family_id char(36) NOT NULL,
	MODIFY authenticated_at datetime NOT NULL,
	ADD KEY idx_refresh_tokens_family (family_id);
