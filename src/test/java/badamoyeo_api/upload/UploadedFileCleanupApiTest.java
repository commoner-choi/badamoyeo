package badamoyeo_api.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import badamoyeo_api.support.ApiIntegrationTest;
import badamoyeo_api.support.TestImages;
import badamoyeo_api.upload.service.UnusedUploadSweeper;

/**
 * /uploads 는 로그인 없이 열린다. 지운 글의 사진, 바꾸기 전 프로필 사진, 올리기만 하고 쓰지 않은 사진이
 * 디스크에 계속 남아 누구나 내려받을 수 있었고, 탈퇴해도 지워지지 않았다.
 */
class UploadedFileCleanupApiTest extends ApiIntegrationTest {
	@Autowired
	private UnusedUploadSweeper sweeper;

	@Test
	void 글을_지우면_그_글의_사진_파일도_지운다() throws Exception {
		String user = signup("서퍼");
		String photo = uploadPostImage(user);
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "사진 글", List.of(photo));

		mockMvc.perform(delete("/posts/" + postId).header("Authorization", user)).andExpect(status().isNoContent());

		assertThat(fileOf(photo)).doesNotExist();
	}

	@Test
	void 다른_글에도_쓰인_사진은_남긴다() throws Exception {
		String user = signup("서퍼");
		String photo = uploadPostImage(user);
		long spotId = createSpot("인구해변", "강원", 37.969, 128.761);
		long first = createPost(spotId, user, "첫 글", List.of(photo));
		createPost(spotId, user, "둘째 글", List.of(photo));

		mockMvc.perform(delete("/posts/" + first).header("Authorization", user)).andExpect(status().isNoContent());

		assertThat(fileOf(photo)).exists();
	}

	@Test
	void 글을_고쳐_뺀_사진_파일만_지운다() throws Exception {
		String user = signup("서퍼");
		String removed = uploadPostImage(user);
		String kept = uploadPostImage(user);
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "사진 글", List.of(removed, kept));

		updatePost(user, postId, List.of(kept));

		assertThat(fileOf(removed)).doesNotExist();
		assertThat(fileOf(kept)).exists();
	}

	@Test
	void 사진_목록_없이_글만_고치면_사진은_그대로다() throws Exception {
		String user = signup("서퍼");
		String photo = uploadPostImage(user);
		long postId = createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "사진 글", List.of(photo));

		updatePost(user, postId, null);

		mockMvc.perform(get("/posts/" + postId)).andExpect(jsonPath("$.imageUrls[0]").value(photo));
		assertThat(fileOf(photo)).exists();
	}

	@Test
	void 프로필_사진을_바꾸면_예전_사진_파일을_지운다() throws Exception {
		String user = signup("서퍼");
		String before = uploadProfileImage(user);

		String after = uploadProfileImage(user);

		assertThat(fileOf(before)).doesNotExist();
		assertThat(fileOf(after)).exists();
	}

	@Test
	void 하루_넘게_어디에도_쓰이지_않은_업로드는_정리한다() throws Exception {
		String user = signup("서퍼");
		String abandoned = uploadPostImage(user);
		String fresh = uploadPostImage(user);
		String attached = uploadPostImage(user);
		createPost(createSpot("인구해변", "강원", 37.969, 128.761), user, "사진 글", List.of(attached));
		makeOld(abandoned);
		makeOld(attached);

		sweeper.sweep();

		assertThat(fileOf(abandoned)).doesNotExist();
		assertThat(fileOf(fresh)).exists();
		assertThat(fileOf(attached)).exists();
	}

	private void updatePost(String user, long postId, List<String> imageUrls) throws Exception {
		Map<String, Object> body = new HashMap<>(Map.of("title", "고친 글", "content", "고친 내용"));
		if (imageUrls != null) {
			body.put("imageUrls", imageUrls);
		}
		mockMvc.perform(patch("/posts/" + postId).header("Authorization", user)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(body)))
			.andExpect(status().isOk());
	}

	private String uploadPostImage(String user) throws Exception {
		return upload("/posts/images", "images", user, "$.imageUrls[0]");
	}

	private String uploadProfileImage(String user) throws Exception {
		return upload("/users/me/image", "image", user, "$.profileImageUrl");
	}

	private String upload(String path, String part, String authorization, String jsonPath) throws Exception {
		String body = mockMvc.perform(multipart(path)
				.file(new MockMultipartFile(part, "a.png", "image/png", TestImages.png(8, 8)))
				.header("Authorization", authorization))
			.andExpect(status().is2xxSuccessful())
			.andReturn().getResponse().getContentAsString();
		String url = com.jayway.jsonpath.JsonPath.read(body, jsonPath);
		assertThat(fileOf(url)).exists();
		return url;
	}

	private void makeOld(String url) throws Exception {
		Files.setLastModifiedTime(fileOf(url), FileTime.from(Instant.now().minus(Duration.ofDays(2))));
	}

	private Path fileOf(String url) {
		return Path.of("build/test-uploads", url.substring("/uploads/".length()));
	}
}
