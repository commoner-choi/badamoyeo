-- Access token version migration for an existing database.
-- New databases are created by Flyway (src/main/resources/db/migration) instead.
-- Apply once before deploying the server that checks token versions.
--
-- Access tokens carry this number. Raising it (password change) rejects every token issued before,
-- and the server also rejects tokens of users whose status is no longer ACTIVE (withdrawal).
ALTER TABLE users
	ADD COLUMN token_version int NOT NULL DEFAULT 0 AFTER status,
	ALGORITHM=INSTANT;
