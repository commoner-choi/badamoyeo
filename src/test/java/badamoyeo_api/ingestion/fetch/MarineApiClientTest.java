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

	@Test
	void 전체_건수가_없는_응답은_0건이_아니라_실패다() {
		// 0건으로 읽으면 첫 블록만 저장하고 끝내면서 "모두 받았다"고 보고한다.
		assertThatThrownBy(() -> fetch("""
			{"response":{"header":{"resultCode":"00"},"body":{"items":{"item":[{"row":1}]}}}}
			"""))
			.isInstanceOfSatisfying(MarineFetchException.class, exception -> assertThat(exception.retryable()).isTrue());
	}

	@Test
	void 오류에_남기는_응답은_한_줄로_줄인다() {
		assertThatThrownBy(() -> fetch("<html>\n\t<body>\r\n점검 중</body>\n</html>"))
			.hasMessageContaining("<html> <body> 점검 중</body> </html>");
	}

	private static FetchPage fetchWithResultCode(String code, String message) {
		return fetch("""
			{"response":{"header":{"resultCode":"%s","resultMsg":"%s"}}}
			""".formatted(code, message));
	}

	private static FetchPage fetch(String body) {
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		server.expect(requestTo(REQUEST)).andRespond(withSuccess(body, new MediaType("application", "json", java.nio.charset.StandardCharsets.UTF_8)));
		return new MarineApiClient(new ObjectMapper(), builder.build()).fetch(REQUEST);
	}

	@Test
	void 포털이_XML로_답한_오류도_같은_기준으로_나눈다() {
		// type=json 이어도 키 오류와 호출량 초과는 XML 로 온다. 잘린 JSON 으로 보면 다시 부르고 나눠 불러 한도를 더 쓴다.
		String error = """
			<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>
			<returnAuthMsg>%s</returnAuthMsg><returnReasonCode>%s</returnReasonCode></cmmMsgHeader></OpenAPI_ServiceResponse>
			""";

		assertThatThrownBy(() -> fetch(error.formatted("SERVICE_KEY_IS_NOT_REGISTERED_ERROR", "30")))
			.hasMessageContaining("SERVICE_KEY_IS_NOT_REGISTERED_ERROR")
			.isInstanceOfSatisfying(MarineFetchException.class, exception -> assertThat(exception.retryable()).isFalse());
		assertThatThrownBy(() -> fetch(error.formatted("LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR", "22")))
			.isInstanceOfSatisfying(MarineFetchException.class, exception -> assertThat(exception.splittable()).isFalse());
	}
}
