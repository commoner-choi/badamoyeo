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
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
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
	"app.upload.directory=build/test-uploads",
	// IP 하나(127.0.0.1)로 모든 테스트가 가입하므로 IP 한도만 넉넉히 둔다. 이메일 한도는 테스트마다 주소가 달라 그대로 둔다.
	"app.auth.email-code.per-ip-hourly=100000"
})
@AutoConfigureMockMvc
@Import(TestMailbox.class)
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

	@Autowired
	protected TestMailbox.Inbox mailbox;

	/** 인증번호 요청 한도는 서버 메모리에 이메일별로 남는다. 테스트끼리 섞이지 않게 테스트마다 다른 주소를 쓴다. */
	private String run;

	@BeforeEach
	void clearTables() {
		run = Long.toString(System.nanoTime(), 36);
		mailbox.clear();
		jdbc.update("DELETE FROM comments WHERE parent_comment_id IS NOT NULL");
		List.of("email_verification_codes", "comments", "post_likes", "post_images", "posts", "favorite_spots", "refresh_tokens",
			"ai_spot_recommendations", "ai_spot_analyses", "marine_forecasts", "spots", "users").forEach(table -> jdbc.update("DELETE FROM " + table));
	}

	/** 화면처럼 인증번호를 받아 가입하고 Authorization 헤더 값을 돌려준다. */
	protected String signup(String nickname) throws Exception {
		String email = emailOf(nickname);
		requestCode("/auth/signup/code", email).andExpect(status().isNoContent());
		JsonNode response = postJson("/auth/signup", null, Map.of(
			"email", email, "password", PASSWORD, "nickname", nickname, "verificationCode", mailbox.awaitCodeTo(email)));
		return "Bearer " + response.get("accessToken").asText();
	}

	/** 메일을 거치지 않고 인증번호를 바로 넣는다. 서버가 만드는 것과 같은 해시로 저장한다. */
	protected void storeCode(String purpose, String email, String code) {
		jdbc.update("INSERT INTO email_verification_codes (email, purpose, code_hash, expires_at, created_at) "
				+ "VALUES (?, ?, SHA2(CONCAT(?, ':', LOWER(?), ':', ?), 256), ?, ?)",
			email, purpose, purpose, email, code, java.time.LocalDateTime.now().plusMinutes(10), java.time.LocalDateTime.now());
	}

	protected ResultActions requestCode(String path, String email) throws Exception {
		return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
			.content(objectMapper.writeValueAsString(Map.of("email", email))));
	}

	/** 이메일에는 한글을 쓸 수 없어 한글 닉네임은 코드로 바꿔 넣는다. */
	protected String emailOf(String nickname) {
		String name = nickname.matches("[A-Za-z0-9]+") ? nickname : "u" + Integer.toHexString(nickname.hashCode());
		return name + "." + run + "@example.test";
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
