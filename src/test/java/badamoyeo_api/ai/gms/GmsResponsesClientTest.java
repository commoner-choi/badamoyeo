package badamoyeo_api.ai.gms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisContent;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

class GmsResponsesClientTest {
	private final GmsResponsesClient client = new GmsResponsesClient(
		new ObjectMapper(),
		"http://localhost/unused",
		"unused",
		60
	);

	@Test
	void reportsIncompleteReasonWhenResponseHasNoOutputText() throws Exception {
		var response = new ObjectMapper().readTree("""
			{
			  "status": "incomplete",
			  "incomplete_details": {"reason": "max_output_tokens"},
			  "output": []
			}
			""");

		assertThatThrownBy(() -> client.outputText(response))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("max_output_tokens");
	}

	@Test
	void 쓰지_않는_필드가_섞인_답도_버리지_않는다() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			byte[] body = """
				{"output":[{"type":"message","content":[{"type":"output_text",
				 "text":"{\\"recommendationReason\\":\\"파고가 낮습니다.\\",\\"confidence\\":0.9}"}]}]}
				""".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			GmsResponsesClient local = new GmsResponsesClient(new ObjectMapper(),
				"http://127.0.0.1:" + server.getAddress().getPort() + "/", "test-key", 5);

			assertThat(local.completeJson("model", "지시", "입력", 100, AiSpotAnalysisContent.class).recommendationReason())
				.isEqualTo("파고가 낮습니다.");
		} finally {
			server.stop(0);
		}
	}
}
