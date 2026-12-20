package badamoyeo_api.post;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 글 사진으로 아무 주소나 받으면 다른 사이트 그림을 끌어다 쓰거나, 글을 본 사람의 접속을 남의 서버로 보내는
 * 추적 이미지를 심을 수 있었다. 이 서버에 올린 사진만 받고, 같은 사진은 한 가지 주소로 저장한다.
 */
class PostImageSourceApiTest extends ApiIntegrationTest {
	private static final String UPLOADED = "/uploads/posts/0b3f4a52-7d0e-4d0c-9a51-2f6c1e7a9b10.png";

	@Test
	void 다른_사이트의_사진_주소는_거절한다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);

		write(spotId, user, List.of("https://tracker.example/pixel.png"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("바다모여에 올린 사진만 붙일 수 있습니다."));
	}

	@Test
	void 프로필_사진을_글_사진으로_쓰지_않는다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);

		write(spotId, user, List.of("/uploads/profiles/0b3f4a52-7d0e-4d0c-9a51-2f6c1e7a9b10.png"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void 절대_주소로_보낸_내_사진은_상대_주소로_저장한다() throws Exception {
		// 화면은 글을 고칠 때 보여 주던 절대 주소를 그대로 보낸다.
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		write(spotId, user, List.of("http://localhost:8080" + UPLOADED)).andExpect(status().isCreated());

		mockMvc.perform(get("/spots/" + spotId + "/posts"))
			.andExpect(jsonPath("$.items[0].imageUrls[0]").value(UPLOADED));
	}

	@Test
	void 프로필_사진도_이_서버에_올린_것만_받는다() throws Exception {
		String user = signup("서퍼");

		mockMvc.perform(patch("/users/me").header("Authorization", user).contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("profileImageUrl", "https://tracker.example/me.png"))))
			.andExpect(status().isBadRequest());
	}

	private org.springframework.test.web.servlet.ResultActions write(long spotId, String user, List<String> imageUrls) throws Exception {
		return mockMvc.perform(post("/spots/" + spotId + "/posts").header("Authorization", user)
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("title", "사진 글", "content", "내용", "imageUrls", imageUrls))));
	}
}
