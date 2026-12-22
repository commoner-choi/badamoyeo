package badamoyeo_api.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.LongConsumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import badamoyeo_api.comment.dto.CommentCreateRequest;
import badamoyeo_api.comment.service.CommentService;
import badamoyeo_api.post.dto.PostCreateRequest;
import badamoyeo_api.post.service.PostLikeService;
import badamoyeo_api.post.service.PostService;
import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 좋아요를 넣으면 외래키 확인이 글 줄에 공유 잠금을 걸고, 이어서 좋아요 수를 올리려면 같은 줄에 배타 잠금이 필요하다.
 * 두 사람이 모두 넣은 뒤에 수를 올리면 서로 기다려 데드락이 나고, 한쪽은 500 을 받았다. 댓글과 글쓰기도 같다.
 */
class ConcurrentReactionApiTest extends ApiIntegrationTest {
	private static final int PEOPLE = 8;
	/** 한 번으로는 엇갈려 지나갈 수 있어 여러 번 겹치게 한다. */
	private static final int ROUNDS = 10;

	@Autowired
	private PostLikeService postLikeService;
	@Autowired
	private CommentService commentService;
	@Autowired
	private PostService postService;

	private final List<Long> userIds = new ArrayList<>();
	private long spotId;
	private String writer;

	@BeforeEach
	void people() throws Exception {
		userIds.clear();
		writer = signup("writer");
		for (int i = 0; i < PEOPLE; i++) {
			jdbc.update("INSERT INTO users (email, nickname) VALUES (?, ?)", "p" + i + "@example.test", "p" + i);
			userIds.add(jdbc.queryForObject("SELECT id FROM users WHERE nickname = ?", Long.class, "p" + i));
		}
		spotId = createSpot("인구해변", "강원", 37.969, 128.761);
	}

	@Test
	void 여러_사람이_동시에_좋아요를_눌러도_모두_성공한다() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			long postId = createPost(spotId, writer, "글" + round, List.of());

			assertThat(failuresOf(userId -> postLikeService.like(postId, userId))).isEmpty();

			assertThat(countOf("like_count", postId)).isEqualTo(PEOPLE);
		}
	}

	@Test
	void 여러_사람이_동시에_댓글을_달아도_모두_성공한다() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			long postId = createPost(spotId, writer, "글" + round, List.of());

			assertThat(failuresOf(userId -> commentService.createComment(postId, userId, new CommentCreateRequest("댓글", null))))
				.isEmpty();

			assertThat(countOf("comment_count", postId)).isEqualTo(PEOPLE);
		}
	}

	@Test
	void 여러_사람이_같은_장소에_동시에_글을_써도_모두_성공한다() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			assertThat(failuresOf(userId -> postService.createPost(spotId, userId, new PostCreateRequest("글", "내용", List.of()))))
				.isEmpty();
		}
		assertThat(jdbc.queryForObject("SELECT post_count FROM spots WHERE id = ?", Integer.class, spotId))
			.isEqualTo(PEOPLE * ROUNDS);
	}

	private Integer countOf(String column, long postId) {
		return jdbc.queryForObject("SELECT " + column + " FROM posts WHERE id = ?", Integer.class, postId);
	}

	/** 사람마다 한 번씩 한꺼번에 부르고, 실패한 까닭을 모아 돌려준다. */
	private List<String> failuresOf(LongConsumer action) throws InterruptedException {
		ExecutorService pool = Executors.newFixedThreadPool(PEOPLE);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<?>> results = new ArrayList<>();
		for (Long userId : userIds) {
			results.add(pool.submit(() -> {
				start.await();
				action.accept(userId);
				return null;
			}));
		}
		start.countDown();
		List<String> failures = new ArrayList<>();
		for (Future<?> result : results) {
			try {
				result.get();
			} catch (ExecutionException exception) {
				failures.add(exception.getCause().getClass().getSimpleName());
			}
		}
		pool.shutdown();
		return failures;
	}
}
