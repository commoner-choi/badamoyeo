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
import org.springframework.transaction.support.TransactionTemplate;

import badamoyeo_api.comment.dto.CommentCreateRequest;
import badamoyeo_api.comment.service.CommentService;
import badamoyeo_api.post.dto.PostCreateRequest;
import badamoyeo_api.post.service.PostLikeService;
import badamoyeo_api.post.service.PostService;
import badamoyeo_api.support.ApiIntegrationTest;
import badamoyeo_api.user.service.WithdrawalService;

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
	@Autowired
	private WithdrawalService withdrawalService;
	@Autowired
	private TransactionTemplate transactionTemplate;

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

	/** 답글은 글을 잡고 원댓글을, 삭제는 원댓글을 잡고 글을 기다렸다. */
	@Test
	void 원댓글을_지우는_순간에_답글을_달아도_데드락이_나지_않는다() throws Exception {
		long deleter = userIds.get(0);
		for (int round = 0; round < ROUNDS; round++) {
			long postId = createPost(spotId, writer, "글" + round, List.of());
			long commentId = commentService.createComment(postId, deleter, new CommentCreateRequest("댓글", null)).commentId();

			// 삭제가 먼저 끝나면 답글은 "답글을 달 댓글을 찾을 수 없습니다"(400)로 거절되는 것이 맞다.
			assertThat(failuresOf(userId -> {
				if (userId == deleter) {
					commentService.deleteComment(commentId, userId);
				} else {
					commentService.createComment(postId, userId, new CommentCreateRequest("답글", commentId));
				}
			})).allMatch("ResponseStatusException"::equals);

			assertThat(countOf("comment_count", postId)).isEqualTo(jdbc.queryForObject(
				"SELECT COUNT(*) FROM comments WHERE post_id = ? AND status = 'ACTIVE'", Integer.class, postId));
		}
	}

	/** 탈퇴는 장소를 잡고 글을, 글 삭제는 글을 잡고 장소를 기다렸다. */
	@Test
	void 댓글을_단_사람들이_탈퇴하는_순간에_글을_지워도_데드락이_나지_않는다() throws Exception {
		long author = userIds.get(0);
		for (int round = 0; round < ROUNDS; round++) {
			long postId = createPost(spotId, writer, "지울 글" + round, List.of());
			long writerId = jdbc.queryForObject("SELECT user_id FROM posts WHERE id = ?", Long.class, postId);
			for (Long userId : userIds) {
				jdbc.update("UPDATE users SET status = 'ACTIVE' WHERE id = ?", userId);
				postService.createPost(spotId, userId, new PostCreateRequest("탈퇴할 사람의 글", "내용", List.of()));
				commentService.createComment(postId, userId, new CommentCreateRequest("댓글", null));
				postLikeService.like(postId, userId);
			}

			assertThat(failuresOf(userId -> {
				if (userId == author) {
					postService.deletePost(postId, writerId);
				} else {
					transactionTemplate.executeWithoutResult(status -> withdrawalService.withdraw(userId));
				}
			})).isEmpty();

			assertThat(jdbc.queryForObject("SELECT post_count FROM spots WHERE id = ?", Integer.class, spotId)).isEqualTo(
				jdbc.queryForObject("SELECT COUNT(*) FROM posts WHERE spot_id = ? AND status = 'ACTIVE'", Integer.class, spotId));
		}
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
