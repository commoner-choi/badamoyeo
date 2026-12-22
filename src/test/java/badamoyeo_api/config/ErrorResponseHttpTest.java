package badamoyeo_api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import badamoyeo_api.auth.mapper.AuthMapper;
import badamoyeo_api.support.ApiIntegrationTest;

/** 필터와 톰캣이 만드는 오류는 MockMvc 에서 실제와 다르게 보인다. 서버를 띄워 HTTP 로 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
	"JWT_SECRET=test-only-secret-0123456789-abcdefghij",
	"openapi.marine.ingestion.enabled=false",
	"openapi.marine.ingestion.run-on-startup=false",
	"app.upload.directory=build/test-uploads"
})
class ErrorResponseHttpTest extends ApiIntegrationTest {
	@LocalServerPort
	private int port;
	@MockitoSpyBean
	private AuthMapper authMapper;
	private final HttpClient http = HttpClient.newHttpClient();

	@Test
	void 토큰을_확인하다_DB가_끊기면_로그아웃이_아니라_일시적인_문제로_답한다() throws Exception {
		// 전에는 401 이라, DB 가 잠깐 끊기면 화면이 로그인이 풀린 줄 알고 모두를 로그아웃시켰다.
		String authorization = signup("서퍼");
		doThrow(new DataAccessResourceFailureException("db down")).when(authMapper).findTokenState(anyLong());

		for (String path : new String[] {"/users/me", "/spots?experience=surfing"}) {
			HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.header("Authorization", authorization).build(), HttpResponse.BodyHandlers.ofString());

			assertThat(response.statusCode()).as(path).isEqualTo(503);
			assertThat(response.body()).contains("일시적인 문제가 생겼습니다").doesNotContain("db down");
		}
	}

	@Test
	void 잘못된_주소는_로그인하라는_401이_아니라_400이다() throws Exception {
		assertThat(statusOf("GET /spots//1 HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n", 0)).contains(" 400 ");
	}

	@Test
	void 한도를_넘는_사진을_보내도_연결이_끊기지_않고_이유를_답한다() throws Exception {
		// 톰캣은 거절한 요청의 남은 본문을 2MB 까지만 읽고 연결을 끊는다. 그러면 화면은 이유 대신 네트워크 오류를 본다.
		String head = "--b\r\nContent-Disposition: form-data; name=\"image\"; filename=\"a.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n";
		int size = 12 * 1024 * 1024;
		String response = statusOf("POST /users/me/image HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nAuthorization: " + signup("서퍼")
			+ "\r\nContent-Type: multipart/form-data; boundary=b\r\nContent-Length: " + (head.length() + size + 9) + "\r\n\r\n" + head, size);

		assertThat(response).contains(" 400 ").contains("이미지 용량이 너무 큽니다.");
	}

	/** 응답을 먼저 읽지 않고 본문을 끝까지 보내는 브라우저처럼 보낸다. */
	private String statusOf(String head, int bodySize) throws IOException {
		try (Socket socket = new Socket("127.0.0.1", port)) {
			socket.setSoTimeout(10_000);
			var out = socket.getOutputStream();
			out.write(head.getBytes(StandardCharsets.UTF_8));
			byte[] chunk = new byte[64 * 1024];
			Arrays.fill(chunk, (byte) 'a');
			for (int sent = 0; sent < bodySize; sent += chunk.length) {
				out.write(chunk);
			}
			if (bodySize > 0) {
				out.write("\r\n--b--\r\n".getBytes(StandardCharsets.UTF_8));
			}
			out.flush();
			InputStream in = socket.getInputStream();
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
