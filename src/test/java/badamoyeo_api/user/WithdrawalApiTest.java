package badamoyeo_api.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import badamoyeo_api.support.ApiIntegrationTest;
import badamoyeo_api.support.TestImages;

/** 탈퇴 화면은 "작성하신 글, 댓글, 프로필 이미지를 포함한 모든 데이터가 삭제"된다고 안내한다. */
class WithdrawalApiTest extends ApiIntegrationTest {

	@Test
	void 탈퇴하면_쓴_글이_사라지고_다른_사람의_글은_남는다() throws Exception {
		String leaver = signup("탈퇴자");
		String friend = signup("친구");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		long leaverPost = createPost(spotId, leaver, "탈퇴자의 글", List.of());
		createPost(spotId, friend, "친구의 글", List.of());

		withdraw(leaver, PASSWORD).andExpect(status().isNoContent());

		mockMvc.perform(get("/posts/" + leaverPost)).andExpect(status().isNotFound());
		mockMvc.perform(get("/spots/" + spotId + "/posts")).andExpect(jsonPath("$.items[*].title", contains("친구의 글")));
		assertThat(jdbc.queryForObject("SELECT post_count FROM spots", Integer.class)).isEqualTo(1);
	}

	@Test
	void 탈퇴하면_댓글은_지워지고_다른_사람의_답글은_남는다() throws Exception {
		String leaver = signup("탈퇴자");
		String friend = signup("친구");
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), friend, "친구의 글", List.of());
		long commentId = postJson("/posts/" + postId + "/comments", leaver, Map.of("content", "지워질 댓글"))
			.get("commentId").asLong();
		postJson("/posts/" + postId + "/comments", friend, Map.of("content", "남을 답글", "parentCommentId", commentId));
		postJson("/posts/" + postId + "/likes", leaver, Map.of());

		withdraw(leaver, PASSWORD).andExpect(status().isNoContent());

		mockMvc.perform(get("/posts/" + postId + "/comments"))
			.andExpect(jsonPath("$[0].content").value("삭제된 댓글입니다."))
			.andExpect(jsonPath("$[0].writer", nullValue()))
			.andExpect(jsonPath("$[0].children[0].content").value("남을 답글"));
		mockMvc.perform(get("/posts/" + postId))
			.andExpect(jsonPath("$.commentCount").value(1))
			.andExpect(jsonPath("$.likeCount").value(0));
	}

	@Test
	void 탈퇴하면_개인정보와_쓴_내용이_DB에도_남지_않는다() throws Exception {
		String leaver = signup("탈퇴자");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		long postId = createPost(spotId, leaver, "비밀 제목", List.of("/uploads/posts/00000000-0000-0000-0000-00000000000a.png"));
		postJson("/posts/" + postId + "/comments", leaver, Map.of("content", "비밀 댓글"));
		postJson("/spots/" + spotId + "/favorite", leaver, Map.of());

		withdraw(leaver, PASSWORD).andExpect(status().isNoContent());

		assertThat(jdbc.queryForMap("SELECT email, nickname, password, profile_image_url, status FROM users"))
			.doesNotContainValue(emailOf("탈퇴자")).doesNotContainValue("탈퇴자")
			.containsEntry("password", null).containsEntry("status", "DELETED");
		assertThat(jdbc.queryForObject("SELECT CONCAT(title, content) FROM posts", String.class)).isEmpty();
		assertThat(jdbc.queryForObject("SELECT content FROM comments", String.class)).isEmpty();
		for (String table : List.of("post_images", "favorite_spots", "refresh_tokens", "email_verification_codes")) {
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).as(table).isZero();
		}
	}

	@Test
	void 탈퇴한_이메일과_닉네임으로_다시_가입할_수_있다() throws Exception {
		withdraw(signup("탈퇴자"), PASSWORD).andExpect(status().isNoContent());
		// 같은 이메일로 1분 안에 인증번호를 다시 받을 수는 없으므로 번호를 바로 넣는다.
		storeCode("SIGNUP", emailOf("탈퇴자"), "123456");

		String again = postJson("/auth/signup", null, Map.of("email", emailOf("탈퇴자"), "password", PASSWORD,
			"nickname", "탈퇴자", "verificationCode", "123456")).get("accessToken").asText();
		mockMvc.perform(get("/users/me").header("Authorization", "Bearer " + again))
			.andExpect(jsonPath("$.nickname").value("탈퇴자"));
	}

	@Test
	void 올린_사진_파일을_지우되_다른_사람_글에_쓰인_사진은_남긴다() throws Exception {
		String leaver = signup("탈퇴자");
		String friend = signup("친구");
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		String profile = upload("/users/me/image", "image", leaver, "$.profileImageUrl");
		String own = upload("/posts/images", "images", leaver, "$.imageUrls[0]");
		String friends = upload("/posts/images", "images", friend, "$.imageUrls[0]");
		createPost(spotId, friend, "친구의 글", List.of(friends));
		// 화면에서 글을 수정하면 주소가 절대 경로로 저장된다. 남의 사진 주소를 자기 글에 넣을 수도 있다.
		createPost(spotId, leaver, "탈퇴자의 글", List.of("http://localhost:8080" + own, "http://other.test" + friends));

		withdraw(leaver, PASSWORD).andExpect(status().isNoContent());

		assertThat(fileOf(profile)).doesNotExist();
		assertThat(fileOf(own)).doesNotExist();
		assertThat(fileOf(friends)).exists();
	}

	@Test
	void 비밀번호가_틀리면_아무것도_지우지_않는다() throws Exception {
		String user = signup("서퍼");
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "남을 글", List.of());

		withdraw(user, "wrong-password").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("비밀번호가 일치하지 않습니다."));

		mockMvc.perform(get("/posts/" + postId)).andExpect(jsonPath("$.title").value("남을 글"));
	}

	private ResultActions withdraw(String authorization, String password) throws Exception {
		return mockMvc.perform(delete("/users/me").header("Authorization", authorization)
			.contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("password", password))));
	}

	private String upload(String path, String part, String authorization, String jsonPath) throws Exception {
		String body = mockMvc.perform(multipart(path)
				.file(new MockMultipartFile(part, "a.png", "image/png", TestImages.png(8, 8)))
				.header("Authorization", authorization))
			.andReturn().getResponse().getContentAsString();
		String url = com.jayway.jsonpath.JsonPath.read(body, jsonPath);
		assertThat(fileOf(url)).exists();
		return url;
	}

	private Path fileOf(String url) {
		return Path.of("build/test-uploads", url.substring("/uploads/".length()));
	}
}
