package badamoyeo_api.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
 * 액세스 토큰은 서명만 맞으면 만료 전까지 통한다. 그래서 탈퇴하거나 비밀번호를 바꾼 뒤에도
 * 이미 발급한 토큰으로 최대 30분 동안 글을 쓰거나 개인정보를 볼 수 있었다.
 */
class AccessTokenRevocationApiTest extends ApiIntegrationTest {

	@Test
	void 탈퇴한_사용자의_토큰으로는_글을_쓸_수_없다() throws Exception {
		String leaver = signup("탈퇴자");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		mockMvc.perform(delete("/users/me").header("Authorization", leaver)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("password", PASSWORD))))
			.andExpect(status().isNoContent());

		mockMvc.perform(post("/spots/" + spotId + "/posts").header("Authorization", leaver)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("title", "탈퇴 뒤 글", "content", "내용", "imageUrls", List.of()))))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.message").value("로그인이 만료되었습니다. 다시 로그인해 주세요."));
	}

	@Test
	void 비밀번호를_바꾸면_다른_기기의_토큰은_바로_막힌다() throws Exception {
		String thisDevice = signup("서퍼");
		String otherDevice = "Bearer " + postJson("/auth/login", null,
			Map.of("email", emailOf("서퍼"), "password", PASSWORD)).get("accessToken").asText();

		String newToken = "Bearer " + objectMapper.readTree(mockMvc.perform(patch("/users/me/password")
				.header("Authorization", thisDevice)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of(
					"currentPassword", PASSWORD, "newPassword", "new-password", "newPasswordConfirm", "new-password"))))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString()).get("accessToken").asText();

		mockMvc.perform(get("/users/me").header("Authorization", otherDevice)).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/users/me").header("Authorization", thisDevice)).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/users/me").header("Authorization", newToken)).andExpect(status().isOk());
	}
}
