-- 가입 이메일 인증과 비밀번호 찾기에 쓰는 6자리 인증번호 표를 기존 DB 에 만든다(이 기능을 배포하기 전에 한 번 적용).
-- 이미 가입한 사용자는 그대로 로그인할 수 있다. 새로 가입할 때만 인증번호가 필요하다.
CREATE TABLE IF NOT EXISTS email_verification_codes (
	id bigint NOT NULL AUTO_INCREMENT,
	email varchar(255) NOT NULL,
	-- SIGNUP(가입) 또는 PASSWORD_RESET(비밀번호 찾기). 한 용도로 받은 번호는 다른 용도에 쓰지 못한다.
	purpose varchar(20) NOT NULL,
	-- 6자리 번호 원문이 아니라 SHA-256(용도:이메일:번호)만 저장한다.
	code_hash char(64) NOT NULL,
	attempts int NOT NULL DEFAULT '0',
	expires_at datetime NOT NULL,
	-- 쓰였거나 새 번호를 받아 무효가 된 시각.
	used_at datetime DEFAULT NULL,
	created_at datetime NOT NULL,
	PRIMARY KEY (id),
	KEY idx_email_verification_codes_email_purpose (email, purpose, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
