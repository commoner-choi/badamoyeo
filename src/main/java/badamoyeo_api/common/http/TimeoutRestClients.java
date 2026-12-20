package badamoyeo_api.common.http;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 외부 서버를 부르는 RestClient 는 모두 여기서 만든다.
 * RestClient.create() 는 읽기 타임아웃이 없어서, 상대가 답하지 않으면 요청 스레드가 끝없이 묶인다.
 */
public final class TimeoutRestClients {
	private TimeoutRestClients() {
	}

	public static RestClient.Builder builder(Duration connectTimeout, Duration readTimeout) {
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
			HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		return RestClient.builder().requestFactory(factory);
	}
}
