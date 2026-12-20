package badamoyeo_api.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 화면이 보내는 요청 그대로 HTTP 부터 MySQL 8.4 까지 확인한다.
 * 컨테이너는 하나만 띄워 모든 하위 클래스가 함께 쓰고, 데이터는 테스트마다 비운다.
 */
@SpringBootTest(properties = {
	"JWT_SECRET=test-only-secret-0123456789-abcdefghij",
	"OPENAI_API_KEY=",
	"OPENAPI_MARINE_SERVICE_KEY=",
	"openapi.marine.ingestion.enabled=false",
	"openapi.marine.ingestion.run-on-startup=false",
	"app.upload.directory=build/test-uploads"
})
@AutoConfigureMockMvc
public abstract class ApiIntegrationTest {
	protected static final String PASSWORD = "test-password";

	@ServiceConnection
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
		.withCopyFileToContainer(
			MountableFile.forHostPath("docs/schema.sql"),
			"/docker-entrypoint-initdb.d/schema.sql"
		);

	static {
		MYSQL.start();
	}

	@Autowired
	protected MockMvc mockMvc;

	@Autowired
	protected JdbcTemplate jdbc;

	@Autowired
	protected ObjectMapper objectMapper;

	@BeforeEach
	void clearTables() {
		jdbc.update("DELETE FROM comments WHERE parent_comment_id IS NOT NULL");
		List.of("comments", "post_likes", "post_images", "posts", "favorite_spots", "refresh_tokens",
			"ai_spot_recommendations", "ai_spot_analyses", "marine_forecasts", "spots", "users").forEach(table -> jdbc.update("DELETE FROM " + table));
	}

	/** 가입하고 Authorization 헤더 값을 돌려준다. */
	protected String signup(String nickname) throws Exception {
		JsonNode response = postJson("/auth/signup", null, Map.of(
			"email", emailOf(nickname), "password", PASSWORD, "nickname", nickname));
		return "Bearer " + response.get("accessToken").asText();
	}

	protected String emailOf(String nickname) {
		return nickname + "@example.test";
	}

	protected long createSpot(String name, String region, double lat, double lng) {
		jdbc.update("INSERT INTO spots (experience, name, region, lat, lng) VALUES ('surfing', ?, ?, ?, ?)",
			name, region, lat, lng);
		return jdbc.queryForObject("SELECT id FROM spots WHERE name = ?", Long.class, name);
	}

	protected long createPost(long spotId, String authorization, String title, List<String> imageUrls) throws Exception {
		return postJson("/spots/" + spotId + "/posts", authorization,
			Map.of("title", title, "content", "내용", "imageUrls", imageUrls)).get("postId").asLong();
	}

	protected JsonNode postJson(String path, String authorization, Object body) throws Exception {
		var request = post(path).contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
		if (authorization != null) {
			request.header("Authorization", authorization);
		}
		String content = mockMvc.perform(request)
			.andExpect(status().is2xxSuccessful())
			.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		return content.isEmpty() ? null : objectMapper.readTree(content);
	}
}
