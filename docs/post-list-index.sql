-- Post list index migration for an existing database.
-- New databases are created by Flyway (src/main/resources/db/migration) instead.
-- Apply once. Measurements: docs/perf/post-list-query.md

-- The new spot index is added in the same statement that drops the old one,
-- because fk_posts_spot needs an index starting with spot_id at all times.
ALTER TABLE posts
	ADD KEY idx_posts_spot_status_created (spot_id, status, created_at),
	ADD KEY idx_posts_status_created (status, created_at),
	ADD KEY idx_posts_status_popular (status, like_count, comment_count, created_at),
	DROP KEY idx_posts_spot_created,
	ALGORITHM=INPLACE, LOCK=NONE;
