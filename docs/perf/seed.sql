-- 성능 측정용 합성 데이터. 운영 데이터가 아니다. 빈 DB에 src/main/resources/db/migration 의 SQL 을 적용한 뒤 실행한다.
-- 규모: 장소 600곳(체험 6종 x 100), 예보 1년치 약 73만 건, 사용자 2천, 게시글 10만, 좋아요 약 30만.
-- cte_max_recursion_depth 를 100000 이상으로 올려야 한다.
SET SESSION cte_max_recursion_depth = 1000000;

INSERT INTO spots (experience, name, lat, lng, region, post_count)
WITH RECURSIVE n AS (SELECT 0 i UNION ALL SELECT i + 1 FROM n WHERE i < 99)
SELECT e.experience, CONCAT(e.experience, '-장소-', LPAD(n.i, 3, '0')),
	33 + MOD(n.i * 37, 500) / 100, 126 + MOD(n.i * 53, 350) / 100,
	ELT(1 + MOD(n.i, 8), '부산', '제주', '강원', '경북', '경남', '전남', '충남', '인천'), 0
FROM n CROSS JOIN (
	SELECT 'seaTravel' experience UNION ALL SELECT 'swimming' UNION ALL SELECT 'mudflat'
	UNION ALL SELECT 'scuba' UNION ALL SELECT 'fishing' UNION ALL SELECT 'surfing'
) e;

-- 낚시는 대상 어종(variant_key)마다 한 행이라 장소·시간대당 5건, 나머지는 1건이다.
INSERT INTO marine_forecasts
	(spot_id, experience, forecast_date, time_slot, total_index, weather, tide, variant_key, metrics, raw_data)
WITH RECURSIVE d AS (SELECT 0 i UNION ALL SELECT i + 1 FROM d WHERE i < 364)
SELECT s.id, s.experience, DATE_SUB('2026-12-31', INTERVAL d.i DAY), t.slot,
	ELT(1 + MOD(CRC32(CONCAT(s.id, '-', d.i, t.slot, v.k)), 5), '매우좋음', '좋음', '보통', '나쁨', '매우나쁨'),
	'맑음', '7물', IF(s.experience = 'fishing', v.k, ''),
	JSON_OBJECT('waveHeight', 0.5, 'windSpeed', 3.2, 'waterTemperature', 18.1, 'airTemperature', 21.0),
	JSON_OBJECT('predcYmd', '2026-01-01', 'predcNoonSeCd', t.slot, 'totalIndex', '보통', 'lat', s.lat, 'lot', s.lng,
		'avgWvhgt', '0.5', 'avgWspd', '3.2', 'avgWtem', '18.1', 'avgArtmp', '21.0', 'name', s.name, 'pad', REPEAT('x', 200))
FROM spots s
CROSS JOIN d
CROSS JOIN (SELECT '오전' slot UNION ALL SELECT '오후') t
JOIN (SELECT '감성돔' k UNION ALL SELECT '벵에돔' UNION ALL SELECT '우럭' UNION ALL SELECT '농어' UNION ALL SELECT '돌돔') v
	ON s.experience = 'fishing' OR v.k = '감성돔'
ORDER BY d.i DESC, s.id;

INSERT INTO users (email, password, nickname)
WITH RECURSIVE n AS (SELECT 1 i UNION ALL SELECT i + 1 FROM n WHERE i < 2000)
SELECT CONCAT('bench', i, '@example.test'), 'x', CONCAT('bench', i) FROM n;

INSERT INTO posts (spot_id, user_id, title, content, like_count, comment_count, status, created_at)
WITH RECURSIVE n AS (SELECT 1 i UNION ALL SELECT i + 1 FROM n WHERE i < 100000)
SELECT 1 + MOD(i * 7, 600), 1 + MOD(i * 13, 2000), CONCAT('후기 ', i), REPEAT('바다가 좋았어요. ', 30),
	MOD(CRC32(i), 200), MOD(CRC32(i + 7), 40), IF(MOD(i, 20) = 0, 'DELETED', 'ACTIVE'),
	DATE_ADD('2025-12-31', INTERVAL i * 300 SECOND)
FROM n;

INSERT INTO post_images (post_id, image_url, sort_order)
SELECT p.id, CONCAT('/uploads/', p.id, '-', o.n, '.jpg'), o.n
FROM posts p CROSS JOIN (SELECT 0 n UNION ALL SELECT 1) o WHERE MOD(p.id, 2) = 0;

INSERT IGNORE INTO post_likes (post_id, user_id)
SELECT p.id, 1 + MOD(p.id * k.n, 2000) FROM posts p CROSS JOIN (SELECT 11 n UNION ALL SELECT 17 UNION ALL SELECT 23) k;

INSERT IGNORE INTO favorite_spots (spot_id, user_id)
SELECT s.id, u.id FROM spots s JOIN users u ON MOD(s.id + u.id, 60) = 0;

UPDATE spots s
JOIN (SELECT spot_id, COUNT(*) c FROM posts WHERE status = 'ACTIVE' GROUP BY spot_id) p ON p.spot_id = s.id
SET s.post_count = p.c;

INSERT INTO ai_spot_recommendations (experience, forecast_date, spot_id, rank_no, reason)
SELECT experience, '2026-12-17', id, rn, '조건이 좋습니다'
FROM (SELECT id, experience, ROW_NUMBER() OVER (PARTITION BY experience ORDER BY id) rn FROM spots) r WHERE rn <= 6;

ANALYZE TABLE spots, marine_forecasts, posts, post_images, post_likes, favorite_spots, users, ai_spot_recommendations;
