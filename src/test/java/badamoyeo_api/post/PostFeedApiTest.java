package badamoyeo_api.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 장소 화면은 글을 펼쳐 둔 피드로 보여 준다. 목록에는 앞 120자와 첫 사진만 있어서
 * 화면이 글마다 상세를 다시 불렀다. 글 50개면 요청 51개였다.
 * 목록 한 번으로 본문 전체와 사진 전부를 받게 한다.
 */
class PostFeedApiTest extends ApiIntegrationTest {
	private static final String LONG_CONTENT = "파도가 좋았습니다. ".repeat(30).trim();

	@Test
	void 장소_글_목록에_본문_전체와_사진_전부를_순서대로_담는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		write(spotId, user, "사진 세 장", List.of("/uploads/posts/00000000-0000-0000-0000-00000000000a.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000b.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000c.jpg"));

		JsonNode post = items("/spots/" + spotId + "/posts", user).get(0);

		assertThat(post.get("content").asText()).isEqualTo(LONG_CONTENT);
		assertThat(texts(post.get("imageUrls"))).containsExactly("/uploads/posts/00000000-0000-0000-0000-00000000000a.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000b.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000c.jpg");
	}

	@Test
	void 여러_글의_사진이_서로_섞이지_않는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		write(spotId, user, "첫 글", List.of("/uploads/posts/00000000-0000-0000-0000-0000000000f1.jpg"));
		write(spotId, user, "사진 없는 글", List.of());
		write(spotId, user, "셋째 글", List.of("/uploads/posts/00000000-0000-0000-0000-000000000031.jpg", "/uploads/posts/00000000-0000-0000-0000-000000000032.jpg"));

		JsonNode posts = items("/spots/" + spotId + "/posts", user);

		assertThat(titleToImages(posts)).containsExactly(
			Map.entry("셋째 글", List.of("/uploads/posts/00000000-0000-0000-0000-000000000031.jpg", "/uploads/posts/00000000-0000-0000-0000-000000000032.jpg")),
			Map.entry("사진 없는 글", List.of()),
			Map.entry("첫 글", List.of("/uploads/posts/00000000-0000-0000-0000-0000000000f1.jpg")));
	}

	@Test
	void 내_글_목록에도_본문_전체와_사진_전부를_담는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		write(spotId, user, "사진 두 장", List.of("/uploads/posts/00000000-0000-0000-0000-00000000000a.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000b.jpg"));

		JsonNode post = items("/users/me/posts", user).get(0);

		assertThat(post.get("content").asText()).isEqualTo(LONG_CONTENT);
		assertThat(texts(post.get("imageUrls"))).containsExactly("/uploads/posts/00000000-0000-0000-0000-00000000000a.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000b.jpg");
		assertThat(post.get("spotName").asText()).isEqualTo("인구해변");
	}

	@Test
	void 전체_글_목록에도_사진_전부를_담는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		write(spotId, user, "사진 두 장", List.of("/uploads/posts/00000000-0000-0000-0000-00000000000a.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000b.jpg"));

		JsonNode post = items("/posts", user).get(0);

		assertThat(texts(post.get("imageUrls"))).containsExactly("/uploads/posts/00000000-0000-0000-0000-00000000000a.jpg", "/uploads/posts/00000000-0000-0000-0000-00000000000b.jpg");
	}

	private void write(long spotId, String user, String title, List<String> imageUrls) throws Exception {
		postJson("/spots/" + spotId + "/posts", user, Map.of("title", title, "content", LONG_CONTENT, "imageUrls", imageUrls));
	}

	private JsonNode items(String path, String user) throws Exception {
		String body = mockMvc.perform(get(path).header("Authorization", user))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return objectMapper.readTree(body).get("items");
	}

	private List<Map.Entry<String, List<String>>> titleToImages(JsonNode posts) {
		List<Map.Entry<String, List<String>>> result = new ArrayList<>();
		posts.forEach(post -> result.add(Map.entry(post.get("title").asText(), texts(post.get("imageUrls")))));
		return result;
	}

	private List<String> texts(JsonNode array) {
		List<String> result = new ArrayList<>();
		if (array != null) {
			array.forEach(node -> result.add(node.asText()));
		}
		return result;
	}
}
