package badamoyeo_api.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * '더 보기'는 받은 마지막 글보다 오래된 글을 이어서 준다(키셋). 쪽 번호(OFFSET)로 이어 받으면 그 사이에
 * 새 글이 올라오면 받은 글이 또 오고, 글이 지워지면 한 글을 건너뛴다.
 */
class PostCursorApiTest extends ApiIntegrationTest {

	@Test
	void 커서로_끝까지_이어_받는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		for (String title : List.of("1", "2", "3", "4", "5")) {
			createPost(spotId, user, title, List.of());
		}

		JsonNode first = read(get("/spots/" + spotId + "/posts").param("pageSize", "2"));
		JsonNode second = read(get("/spots/" + spotId + "/posts").param("pageSize", "2").param("cursor", first.get("nextCursor").asText()));
		JsonNode last = read(get("/spots/" + spotId + "/posts").param("pageSize", "2").param("cursor", second.get("nextCursor").asText()));

		assertThat(titles(first)).containsExactly("5", "4");
		assertThat(titles(second)).containsExactly("3", "2");
		assertThat(titles(last)).containsExactly("1");
		assertThat(last.get("hasNext").asBoolean()).isFalse();
		assertThat(last.get("nextCursor").isNull()).isTrue();
		assertThat(last.get("totalCount").asLong()).isEqualTo(5);
	}

	@Test
	void 사이에_새_글이_올라와도_받은_글이_다시_오지_않는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		for (String title : List.of("1", "2", "3")) {
			createPost(spotId, user, title, List.of());
		}
		JsonNode first = read(get("/spots/" + spotId + "/posts").param("pageSize", "2"));

		createPost(spotId, user, "새 글", List.of());

		JsonNode next = read(get("/spots/" + spotId + "/posts").param("pageSize", "2").param("cursor", first.get("nextCursor").asText()));
		assertThat(titles(next)).containsExactly("1");
	}

	@Test
	void 사이에_글이_지워져도_건너뛰지_않는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		long oldest = createPost(spotId, user, "1", List.of());
		createPost(spotId, user, "2", List.of());
		long newest = createPost(spotId, user, "3", List.of());
		JsonNode first = read(get("/spots/" + spotId + "/posts").param("pageSize", "2"));

		mockMvc.perform(delete("/posts/" + newest).header("Authorization", user)).andExpect(status().is2xxSuccessful());

		JsonNode next = read(get("/spots/" + spotId + "/posts").param("pageSize", "2").param("cursor", first.get("nextCursor").asText()));
		assertThat(titles(next)).containsExactly("1");
		assertThat(next.get("items").get(0).get("postId").asLong()).isEqualTo(oldest);
	}

	@Test
	void 내_글도_커서로_이어_받는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		for (String title : List.of("1", "2", "3")) {
			createPost(spotId, user, title, List.of());
		}

		JsonNode first = read(get("/users/me/posts").header("Authorization", user).param("pageSize", "2"));
		JsonNode next = read(get("/users/me/posts").header("Authorization", user).param("pageSize", "2")
			.param("cursor", first.get("nextCursor").asText()));

		assertThat(titles(first)).containsExactly("3", "2");
		assertThat(titles(next)).containsExactly("1");
	}

	@Test
	void 잘못된_커서는_400() throws Exception {
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);

		mockMvc.perform(get("/spots/" + spotId + "/posts").param("cursor", "not-a-cursor"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("목록을 이어 받을 위치가 올바르지 않습니다. 처음부터 다시 불러 주세요."));
	}

	private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
		return objectMapper.readTree(mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
	}

	private static List<String> titles(JsonNode page) {
		List<String> titles = new ArrayList<>();
		page.get("items").forEach(item -> titles.add(item.get("title").asText()));
		return titles;
	}
}
