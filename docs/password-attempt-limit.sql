-- Password attempt limit migration for an existing database.
-- New databases are created by Flyway (src/main/resources/db/migration) instead.
-- Apply once before deploying the server that limits password attempts.
--
-- Login, password change and withdrawal count wrong passwords per account.
-- After 5 wrong passwords in a row the account rejects passwords for 15 minutes.
ALTER TABLE users
	ADD COLUMN failed_password_count int NOT NULL DEFAULT 0 AFTER token_version,
	ADD COLUMN password_locked_until datetime DEFAULT NULL AFTER failed_password_count,
	ALGORITHM=INSTANT;
