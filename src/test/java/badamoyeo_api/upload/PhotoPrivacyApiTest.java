package badamoyeo_api.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import badamoyeo_api.support.ApiIntegrationTest;
import badamoyeo_api.support.TestImages;

/** 글·프로필 사진을 올리면 찍은 위치가 지워진 사진만 저장되고, 사진이 아닌 파일은 받지 않는다. */
class PhotoPrivacyApiTest extends ApiIntegrationTest {
	@Test
	void 글_사진에서_위치_정보를_지우고_저장한다() throws Exception {
		String user = signup("서퍼");
		byte[] phone = TestImages.phoneJpeg(TestImages.solid(64, 48, BufferedImage.TYPE_INT_RGB), 1);

		String body = mockMvc.perform(multipart("/posts/images")
				.file(new MockMultipartFile("images", "beach.jpg", "image/jpeg", phone))
				.header("Authorization", user))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		String url = com.jayway.jsonpath.JsonPath.read(body, "$.imageUrls[0]");
		byte[] stored = Files.readAllBytes(Path.of("build/test-uploads", url.substring("/uploads/".length())));
		assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(TestImages.GPS_TEXT);
	}

	@Test
	void 프로필_사진도_사진이_아니면_받지_않는다() throws Exception {
		mockMvc.perform(multipart("/users/me/image")
				.file(new MockMultipartFile("image", "me.png", "image/png", "not an image".getBytes(StandardCharsets.UTF_8)))
				.header("Authorization", signup("서퍼")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("사진 파일이 아닙니다. jpg, png, gif, webp 사진을 올려 주세요."));
	}

	@Test
	void 올린_사진은_브라우저가_다시_받지_않고_중간_캐시에는_남기지_않는다() throws Exception {
		String body = mockMvc.perform(multipart("/posts/images")
				.file(new MockMultipartFile("images", "a.png", "image/png", TestImages.png(8, 8)))
				.header("Authorization", signup("서퍼")))
			.andReturn().getResponse().getContentAsString();

		mockMvc.perform(get((String) com.jayway.jsonpath.JsonPath.read(body, "$.imageUrls[0]")))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "max-age=2592000, private, immutable"));
	}
}
