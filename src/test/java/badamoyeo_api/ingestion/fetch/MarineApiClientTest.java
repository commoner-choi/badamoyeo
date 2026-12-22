package badamoyeo_api.ingestion.fetch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.ObjectMapper;

class MarineApiClientTest {
	private static final URI REQUEST = URI.create("https://example.test/forecast");

	@Test
	void 데이터_없음은_실패가_아니라_빈_결과다() {
		// 03 을 실패로 보면 예보가 아직 없는 날마다 "받지 못한 구간"이 남아 진짜 장애와 구분되지 않는다.
		FetchPage page = fetchWithResultCode("03", "NODATA_ERROR");

		assertThat(page.items()).isEmpty();
		assertThat(page.totalCount()).isZero();
	}

	@Test
	void 호출_한도_초과는_다시_시도하되_나누지_않고_잘못된_키는_바로_포기한다() {
		assertThatThrownBy(() -> fetchWithResultCode("22", "LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR"))
			.isInstanceOfSatisfying(MarineFetchException.class, exception -> {
				assertThat(exception.retryable()).isTrue();
				assertThat(exception.splittable()).isFalse();
			});
		assertThatThrownBy(() -> fetchWithResultCode("30", "SERVICE_KEY_IS_NOT_REGISTERED_ERROR"))
			.isInstanceOfSatisfying(MarineFetchException.class,
				exception -> assertThat(exception.retryable()).isFalse());
	}

	private static FetchPage fetchWithResultCode(String code, String message) {
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		server.expect(requestTo(REQUEST)).andRespond(withSuccess("""
			{"response":{"header":{"resultCode":"%s","resultMsg":"%s"}}}
			""".formatted(code, message), MediaType.APPLICATION_JSON));
		return new MarineApiClient(new ObjectMapper(), builder.build()).fetch(REQUEST);
	}
}
