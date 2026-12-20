package badamoyeo_api.common;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.hamcrest.Matcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;

import badamoyeo_api.support.ApiIntegrationTest;

/** 화면은 서버가 준 message 를 그대로 보여 준다. 그래서 문구까지 사용자가 읽을 수 있어야 한다. */
class ErrorMessageApiTest extends ApiIntegrationTest {
	private static final Matcher<String> KOREAN = matchesPattern(".*[가-힣].*");

	@ParameterizedTest
	@ValueSource(strings = {
		"/spots",
		"/spots?experience=surfing&targetDate=2026-13-40",
		"/posts/abc",
	})
	void 잘못된_요청은_서버_오류가_아니라_400이다(String uri) throws Exception {
		mockMvc.perform(get(uri)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", KOREAN));
	}

	@ParameterizedTest
	@CsvSource({
		"not-an-email, test-password, 서퍼, 올바른 이메일을 입력해 주세요.",
		"a@example.test, 1234567, 서퍼, 비밀번호는 8자 이상이어야 합니다.",
		// BCrypt 는 72바이트까지만 받는다. 한글 25자(75바이트)를 넣으면 500 이 났다.
		"a@example.test, 가나다라마바사아자차카타파하가나다라마바사아자차카타, 서퍼, '비밀번호가 너무 깁니다. 영문 72자, 한글 24자 이하로 입력해 주세요.'",
		"a@example.test, test-password, 가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가, 닉네임은 40자 이하여야 합니다.",
	})
	void 가입할_수_없는_이유를_알려_준다(String email, String password, String nickname, String message) throws Exception {
		mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("email", email, "password", password, "nickname", nickname))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value(message));
	}

	@Test
	void 너무_긴_새_비밀번호는_이유를_알려_준다() throws Exception {
		String user = signup("서퍼");
		String tooLong = "가".repeat(25);

		mockMvc.perform(patch("/users/me/password").header("Authorization", user).contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of(
					"currentPassword", PASSWORD, "newPassword", tooLong, "newPasswordConfirm", tooLong))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("비밀번호가 너무 깁니다. 영문 72자, 한글 24자 이하로 입력해 주세요."));
	}

	@Test
	void 너무_뒤의_페이지는_오류가_아니라_빈_목록이다() throws Exception {
		// (page - 1) * pageSize 가 int 를 넘으면 음수 OFFSET 이 되어 SQL 오류와 500 이 났다.
		mockMvc.perform(get("/posts").param("page", "2147483647").param("pageSize", "100"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items").isEmpty());
	}

	@Test
	void 너무_긴_사진_주소는_이유를_알려_준다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		String tooLong = "/uploads/posts/" + "a".repeat(500) + ".jpg";

		mockMvc.perform(post("/spots/" + spotId + "/posts").header("Authorization", user).contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("title", "제목", "content", "내용", "imageUrls", List.of(tooLong)))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("사진 주소가 너무 깁니다."));
		mockMvc.perform(patch("/users/me").header("Authorization", user).contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("profileImageUrl", tooLong))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("사진 주소가 너무 깁니다."));
	}

	@Test
	void 이미_가입한_이메일이면_알려_준다() throws Exception {
		signup("서퍼");

		mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(
					Map.of("email", emailOf("서퍼"), "password", PASSWORD, "nickname", "다른이름"))))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.message").value("이미 가입된 이메일입니다."));
	}

	@Test
	void 닉네임을_바꿀_때도_길이를_확인한다() throws Exception {
		mockMvc.perform(patch("/users/me").header("Authorization", signup("서퍼")).contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("nickname", "가".repeat(41)))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("닉네임은 40자 이하여야 합니다."));
	}

	@Test
	void 너무_긴_글과_댓글은_이유를_알려_준다() throws Exception {
		String user = signup("서퍼");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		long postId = createPost(spotId, user, "첫 글", List.of());

		mockMvc.perform(post("/posts/" + postId + "/comments").header("Authorization", user)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("content", "가".repeat(1001)))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("댓글은 1000자 이하여야 합니다."));
		mockMvc.perform(post("/spots/" + spotId + "/posts").header("Authorization", user)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("title", "제목", "content", "가".repeat(2001)))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("내용은 2000자 이하여야 합니다."));
	}

	@Test
	void 로그인하지_않았으면_401로_알려_준다() throws Exception {
		mockMvc.perform(get("/users/me"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.message").value("로그인이 필요합니다."));
	}

	@Test
	void 잘못된_토큰의_안내도_한글이_깨지지_않는다() throws Exception {
		mockMvc.perform(get("/users/me").header("Authorization", "Bearer broken"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.message").value("로그인 정보가 올바르지 않습니다. 다시 로그인해 주세요."));
	}
}
