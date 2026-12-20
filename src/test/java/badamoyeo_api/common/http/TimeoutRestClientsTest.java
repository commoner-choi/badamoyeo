package badamoyeo_api.common.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import com.sun.net.httpserver.HttpServer;

/**
 * RestClient.create() 는 읽기 타임아웃이 없다. AI 나 소셜 로그인 서버가 답하지 않으면
 * 요청 스레드가 끝없이 기다리고, 그런 요청이 쌓이면 다른 API 도 응답하지 못한다.
 */
class TimeoutRestClientsTest {
	private final CountDownLatch release = new CountDownLatch(1);
	private HttpServer silentServer;

	@BeforeEach
	void startServerThatNeverAnswers() throws Exception {
		silentServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		silentServer.createContext("/", exchange -> {
			try {
				release.await();
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			}
			exchange.close();
		});
		silentServer.start();
	}

	@AfterEach
	void stop() {
		release.countDown();
		silentServer.stop(0);
	}

	@Test
	void 답이_없으면_정한_시간_뒤에_포기한다() {
		var client = TimeoutRestClients.builder(Duration.ofSeconds(1), Duration.ofMillis(300)).build();
		String url = "http://127.0.0.1:" + silentServer.getAddress().getPort() + "/slow";

		long startedAt = System.nanoTime();
		assertThatThrownBy(() -> client.get().uri(url).retrieve().body(String.class))
			.isInstanceOf(ResourceAccessException.class);

		assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(3));
	}
}
