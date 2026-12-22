package badamoyeo_api.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import badamoyeo_api.comment.service.CommentService;
import badamoyeo_api.post.dto.PostUpdateRequest;
import badamoyeo_api.post.service.PostService;
import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 두 번 누른 삭제가 동시에 들어오면 둘 다 ACTIVE 를 읽고 지난다. 두 번째 UPDATE 는 바뀐 줄이 없는데도
 * 글 수와 댓글 수를 한 번 더 깎아서, 화면의 숫자와 인기순이 실제와 달라졌다.
 */
class ConcurrentDeleteApiTest extends ApiIntegrationTest {
	private static final int CLICKS = 8;

	@Autowired
	private PostService postService;
	@Autowired
	private CommentService commentService;
	@Autowired
	private PlatformTransactionManager transactionManager;

	@Test
	void 같은_글을_동시에_여러_번_지워도_글_수는_하나만_줄어든다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		createPost(spotId, user, "남을 글", List.of());
		long postId = createPost(spotId, user, "지울 글", List.of());
		long userId = userIdOf("서퍼");

		runAtOnce(() -> {
			postService.deletePost(postId, userId);
			return null;
		});

		assertThat(jdbc.queryForObject("SELECT post_count FROM spots WHERE id = ?", Integer.class, spotId)).isEqualTo(1);
	}

	@Test
	void 같은_댓글을_동시에_여러_번_지워도_댓글_수는_하나만_줄어든다() throws Exception {
		String user = signup("서퍼");
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "글", List.of());
		postJson("/posts/" + postId + "/comments", user, java.util.Map.of("content", "남을 댓글"));
		long commentId = postJson("/posts/" + postId + "/comments", user, java.util.Map.of("content", "지울 댓글"))
			.get("commentId").asLong();
		long userId = userIdOf("서퍼");

		runAtOnce(() -> {
			commentService.deleteComment(commentId, userId);
			return null;
		});

		assertThat(jdbc.queryForObject("SELECT comment_count FROM posts WHERE id = ?", Integer.class, postId)).isEqualTo(1);
	}

	private long userIdOf(String nickname) {
		return jdbc.queryForObject("SELECT id FROM users WHERE nickname = ?", Long.class, nickname);
	}

	/** 출발선에서 기다렸다가 한꺼번에 보낸다. 이미 지워진 뒤에 도착한 요청의 404 는 정상이다. */
	private void runAtOnce(Callable<Void> delete) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(CLICKS);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Void>> results = new ArrayList<>();
		for (int i = 0; i < CLICKS; i++) {
			results.add(pool.submit(() -> {
				start.await();
				try {
					return delete.call();
				} catch (org.springframework.web.server.ResponseStatusException notFound) {
					return null;
				}
			}));
		}
		start.countDown();
		for (Future<Void> result : results) {
			result.get();
		}
		pool.shutdown();
	}

	@Test
	void 지워지는_글을_동시에_고쳐도_지운_글에_사진이_다시_붙지_않는다() throws Exception {
		String user = signup("서퍼");
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "글", List.of());
		long userId = userIdOf("서퍼");
		jdbc.update("INSERT INTO post_images (post_id, image_url, sort_order) VALUES (?, '/uploads/posts/00000000-0000-0000-0000-00000000000a.png', 0)", postId);
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<?> update = new TransactionTemplate(transactionManager).execute(status -> {
				// 삭제가 글을 잡고 있는 동안 수정이 들어온다. 수정은 아직 지워지지 않은 글을 읽고 지난다.
				jdbc.queryForList("SELECT id FROM posts WHERE id = ? FOR UPDATE", postId);
				Future<?> pending = pool.submit(() -> postService.updatePost(postId, userId,
					new PostUpdateRequest("고친 글", "내용", List.of("/uploads/posts/00000000-0000-0000-0000-00000000000a.png"))));
				sleep();
				postService.deletePost(postId, userId);
				return pending;
			});

			assertThatThrownBy(() -> update.get(10, TimeUnit.SECONDS)).hasMessageContaining("404");
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM post_images WHERE post_id = ?", Integer.class, postId)).isZero();
		} finally {
			pool.shutdownNow();
		}
	}

	/** 수정이 글을 읽고 잠금을 기다릴 때까지 시간을 준다. */
	private static void sleep() {
		try {
			Thread.sleep(1000);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
	}
}
