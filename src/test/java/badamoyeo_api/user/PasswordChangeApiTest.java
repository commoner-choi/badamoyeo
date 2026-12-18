package badamoyeo_api.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.support.ApiIntegrationTest;
import jakarta.servlet.http.Cookie;

/**
 * 로그인된 기기를 잠깐 손에 넣은 사람이 비밀번호를 바꿔 계정을 가져가지 못하게 한다.
 * 비밀번호를 바꾸는 이유는 대개 유출이 의심될 때라서, 바꾼 뒤에는 다른 기기의 로그인을 끊는다.
 */
class PasswordChangeApiTest extends ApiIntegrationTest {
	private static final String NEW_PASSWORD = "new-password";

	@Test
	void 현재_비밀번호가_틀리면_바꾸지_않는다() throws Exception {
		String user = signup("서퍼");

		changePassword(user, "wrong-password", NEW_PASSWORD)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("현재 비밀번호가 일치하지 않습니다."));

		login(PASSWORD).andExpect(status().isOk());
	}

	@Test
	void 현재_비밀번호를_보내지_않으면_바꾸지_않는다() throws Exception {
		String user = signup("서퍼");

		changePassword(user, null, NEW_PASSWORD)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("현재 비밀번호를 입력해 주세요."));

		login(PASSWORD).andExpect(status().isOk());
	}

	@Test
	void 바꾸면_다른_기기의_로그인이_풀린다() throws Exception {
		String user = signup("서퍼");
		Cookie otherDevice = refreshCookieOf(login(PASSWORD).andReturn());

		changePassword(user, PASSWORD, NEW_PASSWORD).andExpect(status().isOk());

		refresh(otherDevice).andExpect(status().isUnauthorized());
		login(PASSWORD).andExpect(status().isUnauthorized());
	}

	@Test
	void 바꾼_기기는_새_토큰을_받아_로그인이_유지된다() throws Exception {
		signup("서퍼");
		MvcResult thisDevice = login(PASSWORD).andReturn();

		MvcResult changed = changePassword(bearerOf(thisDevice), PASSWORD, NEW_PASSWORD)
			.andExpect(status().isOk())
			// 화면은 /auth/refresh 에만 쿠키를 보내므로 로그인할 때와 같은 경로로 내려 줘야 한다.
			.andExpect(cookie().path("refreshToken", "/auth"))
			.andExpect(cookie().httpOnly("refreshToken", true))
			.andReturn();

		refresh(refreshCookieOf(thisDevice)).andExpect(status().isUnauthorized());
		refresh(refreshCookieOf(changed)).andExpect(status().isOk());
		mockMvc.perform(get("/users/me").header("Authorization", bearerOf(changed)))
			.andExpect(jsonPath("$.nickname").value("서퍼"));
	}

	private ResultActions changePassword(String authorization, String currentPassword, String newPassword)
		throws Exception {
		Map<String, String> body = new HashMap<>();
		body.put("currentPassword", currentPassword);
		body.put("newPassword", newPassword);
		body.put("newPasswordConfirm", newPassword);
		return mockMvc.perform(patch("/users/me/password").header("Authorization", authorization)
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(body)));
	}

	private ResultActions login(String password) throws Exception {
		return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("email", emailOf("서퍼"), "password", password))));
	}

	private ResultActions refresh(Cookie refreshToken) throws Exception {
		return mockMvc.perform(post("/auth/refresh").cookie(refreshToken));
	}

	private Cookie refreshCookieOf(MvcResult result) {
		Cookie cookie = result.getResponse().getCookie("refreshToken");
		assertThat(cookie).as("refreshToken 쿠키").isNotNull();
		return cookie;
	}

	private String bearerOf(MvcResult result) throws Exception {
		return "Bearer " + objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
	}
}
