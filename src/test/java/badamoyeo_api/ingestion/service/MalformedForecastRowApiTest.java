package badamoyeo_api.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.fasterxml.jackson.databind.JsonNode;

import badamoyeo_api.ingestion.dto.IngestionResult;
import badamoyeo_api.ingestion.fetch.BlockFetchOutcome;
import badamoyeo_api.ingestion.fetch.BlockFetcher;
import badamoyeo_api.support.ApiIntegrationTest;

/**
 * 공공 API 가 이름이나 좌표가 빈 줄을 한 줄이라도 보내면 그 블록 저장이 예외로 끝났고,
 * 같은 체험의 뒤쪽 블록도 받지 않았다. 앞에서 저장한 건수도 0으로 보고돼 AI 추천도 건너뛰었다.
 */
@TestPropertySource(properties = "openapi.marine.service-key=test-key")
class MalformedForecastRowApiTest extends ApiIntegrationTest {
	@MockitoBean
	private BlockFetcher blockFetcher;
	@Autowired
	private MarineForecastIngestionService ingestionService;

	@Test
	@SuppressWarnings("unchecked")
	void 잘못된_줄만_건너뛰고_나머지와_뒤쪽_블록은_저장한다() throws Exception {
		when(blockFetcher.fetchAll(any(), anyString(), any())).thenAnswer(invocation -> {
			String label = invocation.getArgument(1);
			Consumer<List<JsonNode>> sink = invocation.getArgument(2);
			if (!label.startsWith("surfing@")) {
				return new BlockFetchOutcome(0, 0, 1, 0, 0, List.of());
			}
			sink.accept(List.of(
				surf("양양 서피비치", "38.0", "128.7"),
				surf("", "38.0", "128.7"),
				surf("좌표 없는 해변", null, "128.7"),
				surf("좌표가 글자인 해변", "북위38", "128.7")
			));
			sink.accept(List.of(surf("부산 송정", "35.17", "129.2")));
			return new BlockFetchOutcome(5, 5, 2, 0, 0, List.of());
		});

		List<IngestionResult> results = ingestionService.ingestAll(LocalDate.of(2026, 12, 20));

		IngestionResult surfing = results.stream().filter(r -> r.experience().equals("surfing")).findFirst().orElseThrow();
		assertThat(surfing.savedCount()).isEqualTo(2);
		assertThat(surfing.skippedCount()).isEqualTo(3);
		assertThat(jdbc.queryForList("SELECT s.name FROM marine_forecasts f JOIN spots s ON s.id = f.spot_id", String.class))
			.containsExactlyInAnyOrder("양양 서피비치", "부산 송정");
	}

	private JsonNode surf(String name, String lat, String lng) {
		Map<String, Object> row = new java.util.HashMap<>();
		row.put("surfPlcNm", name);
		row.put("lat", lat);
		row.put("lot", lng);
		row.put("predcYmd", "2026-12-21");
		row.put("predcNoonSeCd", "오전");
		row.put("totalIndex", "좋음");
		row.put("avgWvhgt", "1.2");
		return objectMapper.valueToTree(row);
	}
}
