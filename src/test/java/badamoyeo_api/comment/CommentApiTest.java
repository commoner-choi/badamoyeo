package badamoyeo_api.comment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;

import badamoyeo_api.support.ApiIntegrationTest;

class CommentApiTest extends ApiIntegrationTest {

	@Test
	void 댓글을_쓰면_화면에_그릴_내용과_작성자를_바로_돌려준다() throws Exception {
		String user = signup("서퍼");
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "첫 글", List.of());

		JsonNode created = postJson("/posts/" + postId + "/comments", user, Map.of("content", " 파도가 좋아요 "));

		assertThat(created.path("commentId").asLong()).isPositive();
		assertThat(created.path("content").asText()).isEqualTo("파도가 좋아요");
		assertThat(created.path("writer").path("nickname").asText()).isEqualTo("서퍼");
		assertThat(created.path("createdAt").asText()).isNotBlank();
	}

	@Test
	void 댓글은_쓴_사람만_고칠_수_있다() throws Exception {
		String writer = signup("서퍼");
		String other = signup("다른사람");
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), writer, "첫 글", List.of());
		long commentId = postJson("/posts/" + postId + "/comments", writer, Map.of("content", "처음")).path("commentId").asLong();

		editComment(commentId, other).andExpect(status().isForbidden());
		editComment(commentId, writer).andExpect(status().isOk()).andExpect(jsonPath("$.content").value("고친 댓글"));

		mockMvc.perform(get("/posts/" + postId + "/comments")).andExpect(jsonPath("$[0].content").value("고친 댓글"));
	}

	private ResultActions editComment(long commentId, String authorization) throws Exception {
		return mockMvc.perform(patch("/comments/" + commentId).header("Authorization", authorization)
			.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of("content", "고친 댓글"))));
	}
}
