package badamoyeo_api.comment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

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
}
