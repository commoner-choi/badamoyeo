package badamoyeo_api.post;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import badamoyeo_api.support.ApiIntegrationTest;

/** posts.updated_at 은 행이 바뀌면 저절로 바뀐다. 좋아요 수·댓글 수도 posts 에 있어, 반응만 달려도 고친 글처럼 보였다. */
class PostUpdatedAtApiTest extends ApiIntegrationTest {

	@Test
	void 다른_사람의_반응은_글을_고친_시각을_바꾸지_않는다() throws Exception {
		String writer = signup("writer");
		String reader = signup("reader");
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), writer, "글", List.of());
		jdbc.update("UPDATE posts SET updated_at = '2026-01-01 09:00:00' WHERE id = ?", postId);

		postJson("/posts/" + postId + "/likes", reader, Map.of());
		long commentId = postJson("/posts/" + postId + "/comments", reader, Map.of("content", "댓글")).get("commentId").asLong();
		mockMvc.perform(delete("/posts/" + postId + "/likes").header("Authorization", reader)).andExpect(status().isNoContent());
		mockMvc.perform(delete("/comments/" + commentId).header("Authorization", reader)).andExpect(status().isNoContent());

		mockMvc.perform(get("/posts/" + postId)).andExpect(jsonPath("$.updatedAt").value("2026-01-01T09:00:00"));
	}
}
