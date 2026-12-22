package badamoyeo_api.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
import badamoyeo_api.ingestion.dto.FailedRange;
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
				return new BlockFetchOutcome(0, 0, 1, 0, 0, List.of(), false);
			}
			sink.accept(List.of(
				surf("양양 서피비치", "38.0", "128.7"),
				surf("", "38.0", "128.7"),
				surf("좌표 없는 해변", null, "128.7"),
				surf("좌표가 글자인 해변", "북위38", "128.7")
			));
			sink.accept(List.of(surf("부산 송정", "35.17", "129.2")));
			return new BlockFetchOutcome(5, 5, 2, 0, 0, List.of(), false);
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

	@Test
	void 너무_긴_이름과_대소문자만_다른_이름이_섞여도_같은_블록의_다른_줄은_저장한다() throws Exception {
		// 이름이 200자보다 짧아도 "체험:이름"은 100자를 넘을 수 있고, MySQL 은 Blue 와 BLUE 를 같은 장소로 본다.
		// 둘 다 전에는 그 블록(최대 256줄)을 통째로 잃었다.
		surfingBlock(
			surf("가".repeat(120), "38.0", "128.7"),
			surf("Blue Beach", "38.0", "128.7"),
			surf("BLUE beach", "38.0", "128.7"),
			surf("양양 서피비치", "38.0", "128.7")
		);

		IngestionResult surfing = ingestSurfing();

		assertThat(surfing.skippedCount()).isEqualTo(1);
		assertThat(jdbc.queryForList("SELECT s.name FROM marine_forecasts f JOIN spots s ON s.id = f.spot_id", String.class))
			.hasSize(2).contains("양양 서피비치");
	}

	@Test
	void 포털이_이름의_괄호를_전각으로_바꿔_보내도_저장한_장소에_이어서_저장한다() throws Exception {
		// MySQL 은 반각 괄호와 전각 괄호(U+FF08)를 같은 글자로 본다.
		surfingBlock(surf("송정해변(부산)", "35.17", "129.2"));
		ingestSurfing();
		jdbc.update("DELETE FROM marine_forecasts");
		surfingBlock(surf("송정해변\uFF08부산\uFF09", "35.17", "129.2"), surf("양양 서피비치", "38.0", "128.7"));

		ingestSurfing();

		assertThat(jdbc.queryForList("SELECT s.name FROM marine_forecasts f JOIN spots s ON s.id = f.spot_id", String.class))
			.containsExactlyInAnyOrder("송정해변(부산)", "양양 서피비치");
	}

	@Test
	void 손으로_내린_장소를_다음_수집이_되살리지_않는다() throws Exception {
		surfingBlock(surf("양양 서피비치", "38.0", "128.7"));
		ingestSurfing();
		jdbc.update("UPDATE spots SET active = 0");

		ingestSurfing();

		assertThat(jdbc.queryForObject("SELECT active FROM spots", Integer.class)).isZero();
	}

	@Test
	void 두_체험이_잇달아_장애면_나머지_체험은_부르지_않는다() {
		when(blockFetcher.fetchAll(any(), anyString(), any()))
			.thenReturn(new BlockFetchOutcome(0, 0, 48, 32, 8, List.of(new FailedRange(1, 0, "down")), true));

		List<IngestionResult> results = ingestionService.ingestAll(LocalDate.of(2026, 12, 20));

		verify(blockFetcher, times(2)).fetchAll(any(), anyString(), any());
		assertThat(results).hasSize(6).allSatisfy(result -> assertThat(result.coverage()).isZero());
	}

	@Test
	void 한_체험만_장애면_나머지는_계속_받는다() {
		when(blockFetcher.fetchAll(any(), anyString(), any())).thenAnswer(invocation -> {
			boolean down = invocation.<String>getArgument(1).startsWith("swimming@");
			return new BlockFetchOutcome(0, 0, 1, 0, 0, down ? List.of(new FailedRange(1, 0, "down")) : List.of(), down);
		});

		ingestionService.ingestAll(LocalDate.of(2026, 12, 20));

		verify(blockFetcher, times(6)).fetchAll(any(), anyString(), any());
	}

	private IngestionResult ingestSurfing() {
		return ingestionService.ingestAll(LocalDate.of(2026, 12, 20)).stream()
			.filter(result -> result.experience().equals("surfing")).findFirst().orElseThrow();
	}

	private void surfingBlock(JsonNode... rows) {
		when(blockFetcher.fetchAll(any(), anyString(), any())).thenAnswer(invocation -> {
			boolean surfing = invocation.<String>getArgument(1).startsWith("surfing@");
			if (surfing) {
				invocation.<Consumer<List<JsonNode>>>getArgument(2).accept(List.of(rows));
			}
			return new BlockFetchOutcome(surfing ? rows.length : 0, surfing ? rows.length : 0, 1, 0, 0, List.of(), false);
		});
	}
}
