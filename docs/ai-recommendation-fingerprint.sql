-- AI recommendation fingerprint migration for an existing database.
-- New databases are created by Flyway (src/main/resources/db/migration) instead.
-- Apply once before deploying the server that regenerates recommendations when forecasts change.
--
-- Recommendations made before this column existed have no fingerprint, so each date is regenerated once.
ALTER TABLE ai_spot_recommendations
	ADD COLUMN source_fingerprint char(64) DEFAULT NULL AFTER reason,
	ALGORITHM=INSTANT;
