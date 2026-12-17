package badamoyeo_api.post.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

import badamoyeo_api.post.dto.PostListRow;

/**
 * 게시글 목록 쿼리를 실제 MySQL 8.4에서 검증한다. 실행 계획이 DB마다 달라 H2로는 확인할 수 없다.
 * 테이블은 배포에 쓰는 docs/schema.sql 로 만들기 때문에 인덱스가 빠지면 여기서 드러난다.
 */
@MybatisTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class PostMapperTest {
	private static final int SPOT_COUNT = 50;
	private static final int POST_COUNT = 3_000;
	private static final long INACTIVE_SPOT_ID = 1;
	private static final long VIEWER_ID = 5;

	@Container
	@ServiceConnection
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
		.withCopyFileToContainer(
			MountableFile.forHostPath("docs/schema.sql"),
			"/docker-entrypoint-initdb.d/schema.sql"
		);

	@Autowired
	private PostMapper postMapper;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@BeforeAll
	static void seed(@Autowired JdbcTemplate jdbc) {
		jdbc.execute("SET SESSION cte_max_recursion_depth = 10000");
		jdbc.update("""
			INSERT INTO spots (experience, name, lat, lng, region, active)
			WITH RECURSIVE n AS (SELECT 1 i UNION ALL SELECT i + 1 FROM n WHERE i < ?)
			SELECT 'surfing', CONCAT('장소', i), 33, 126, '제주', IF(i = ?, 0, 1) FROM n
			""", SPOT_COUNT, INACTIVE_SPOT_ID);
		jdbc.update("""
			INSERT INTO users (email, nickname)
			WITH RECURSIVE n AS (SELECT 1 i UNION ALL SELECT i + 1 FROM n WHERE i < 20)
			SELECT CONCAT(i, '@example.test'), CONCAT('user', i) FROM n
			""");
		// created_at 은 5건씩, like_count 는 더 많이 겹치게 해서 동점 정렬(id 역순)까지 확인한다.
		jdbc.update("""
			INSERT INTO posts (spot_id, user_id, title, content, like_count, comment_count, status, created_at)
			WITH RECURSIVE n AS (SELECT 1 i UNION ALL SELECT i + 1 FROM n WHERE i < ?)
			SELECT 1 + MOD(i, ?), 1 + MOD(i, 20), CONCAT('글', i), '내용', MOD(i * 7, 100), MOD(i, 3),
				IF(MOD(i, 10) = 0, 'DELETED', 'ACTIVE'), DATE_ADD('2026-01-01', INTERVAL FLOOR(i / 5) MINUTE)
			FROM n
			""", POST_COUNT, SPOT_COUNT);
		jdbc.update("INSERT INTO post_likes (post_id, user_id) SELECT id, ? FROM posts WHERE MOD(id, 2) = 0", VIEWER_ID);
		jdbc.queryForList("ANALYZE TABLE spots, users, posts, post_likes");
	}

	@ParameterizedTest
	@ValueSource(strings = {"latest", "popular"})
	void 목록_한_페이지를_만들_때_전체_게시글을_읽지_않는다(String sort) {
		long before = rowsReadInSession();
		List<PostListRow> page = postMapper.findPosts(sort, VIEWER_ID, 20, 0);
		long rowsRead = rowsReadInSession() - before;

		assertThat(page).hasSize(20);
		// 게시글·장소·작성자·좋아요·썸네일을 건당 한 번씩 찾으면 20건에 100행 안팎이다.
		assertThat(rowsRead).as("읽은 행 수 (전체 게시글 %d건)", POST_COUNT).isLessThan(300);
	}

	@Test
	void 최신순은_작성일_역순이고_같으면_나중_글이_먼저다() {
		List<PostListRow> posts = postMapper.findPosts("latest", VIEWER_ID, 100, 0);

		assertThat(posts).isSortedAccordingTo(
			Comparator.comparing(PostListRow::createdAt).thenComparing(PostListRow::postId).reversed());
	}

	@Test
	void 인기순은_좋아요_댓글_작성일_순으로_비교한다() {
		List<PostListRow> posts = postMapper.findPosts("popular", VIEWER_ID, 100, 0);

		assertThat(posts).isSortedAccordingTo(
			Comparator.comparing(PostListRow::likeCount).thenComparing(PostListRow::commentCount)
				.thenComparing(PostListRow::createdAt).thenComparing(PostListRow::postId).reversed());
	}

	@ParameterizedTest
	@ValueSource(strings = {"latest", "popular"})
	void 모든_페이지를_이으면_보여도_되는_글이_빠짐도_중복도_없이_나온다(String sort) {
		List<Long> expected = jdbcTemplate.queryForList("""
			SELECT p.id FROM posts p JOIN spots s ON s.id = p.spot_id WHERE p.status = 'ACTIVE' AND s.active = 1
			""", Long.class);

		List<Long> actual = Stream.iterate(0, offset -> offset < POST_COUNT, offset -> offset + 100)
			.flatMap(offset -> postMapper.findPosts(sort, VIEWER_ID, 100, offset).stream())
			.map(PostListRow::postId)
			.toList();

		assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
		assertThat(postMapper.countPosts()).isEqualTo(expected.size());
	}

	@Test
	void 로그인한_사용자가_누른_좋아요만_liked로_표시한다() {
		assertThat(postMapper.findPosts("latest", VIEWER_ID, 100, 0))
			.allSatisfy(post -> assertThat(post.liked()).isEqualTo(post.postId() % 2 == 0));
		assertThat(postMapper.findPosts("latest", null, 100, 0)).noneMatch(PostListRow::liked);
	}

	/** 이 커넥션이 스토리지 엔진에서 읽은 행 수. 시간과 달리 실행 환경에 흔들리지 않는다. */
	private long rowsReadInSession() {
		return jdbcTemplate.query("SHOW SESSION STATUS LIKE 'Handler_read%'", (rs, rowNum) -> rs.getLong(2))
			.stream()
			.mapToLong(Long::longValue)
			.sum();
	}
}
