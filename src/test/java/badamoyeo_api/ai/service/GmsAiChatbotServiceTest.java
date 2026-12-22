package badamoyeo_api.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import badamoyeo_api.ai.gms.GmsResponsesClient;
import badamoyeo_api.ai.dto.AiSpotSearchResult;
import badamoyeo_api.ai.tool.SpotRecommendationTools;

class GmsAiChatbotServiceTest {
	private final GmsResponsesClient responsesClient = mock(GmsResponsesClient.class);
	private final SpotRecommendationTools spotRecommendationTools = mock(SpotRecommendationTools.class);
	private final GmsAiChatbotService service = new GmsAiChatbotService(
		responsesClient,
		spotRecommendationTools,
		new ObjectMapper(),
		"gpt-5-mini"
	);

	@Test
	void rejectsOutOfScopeQuestionBeforeAiRequest() {
		String content = service.complete("C언어 포인터 알려줘").content();

		assertThat(content).isEqualTo("바다모여에서는 바다 여행, 해수욕, 갯벌 체험, 스쿠버다이빙, 낚시, 서핑 관련 질문만 답변할 수 있어요.");
		verify(responsesClient, never()).execute(any());
	}

	@Test
	void allowsShortMarineLocationQuestion() throws Exception {
		JsonNode response = new ObjectMapper().readTree("{\"output\":[]}");
		when(responsesClient.execute(any())).thenReturn(response);
		when(responsesClient.outputText(response)).thenReturn("신안북동 예보를 확인했어요.");

		assertThat(service.complete("신안 북동 어때?").content()).isEqualTo("신안북동 예보를 확인했어요.");
	}

	@Test
	void hidesToolInternalsFromChatbotResponse() throws Exception {
		JsonNode response = new ObjectMapper().readTree("{\"output\":[]}");
		when(responsesClient.execute(any())).thenReturn(response);
		when(responsesClient.outputText(response))
			.thenReturn("{\"experience\":\"surfing\",\"targetDate\":\"2026-06-29\"}");

		assertThat(service.complete("제주 서핑 장소를 추천해줘").content())
			.isEqualTo("예보 답변을 정리하는 중 문제가 생겼어요. 잠시 후 다시 시도해 주세요.");
	}

	@Test
	void limitsResponseToChatBubbleLength() throws Exception {
		JsonNode response = new ObjectMapper().readTree("{\"output\":[]}");
		when(responsesClient.execute(any())).thenReturn(response);
		when(responsesClient.outputText(response)).thenReturn("가".repeat(600));

		assertThat(service.complete("서핑 준비물을 알려줘").content()).hasSize(500);
	}

	@Test
	void formatsToolResultWithoutSecondAiRequest() throws Exception {
		JsonNode response = new ObjectMapper().readTree("""
			{
			  "output": [
			    {
			      "type": "function_call",
			      "name": "searchMarineSpots",
			      "call_id": "call_1",
			      "arguments": "{\\"experience\\":\\"surfing\\",\\"region\\":\\"제주\\",\\"keyword\\":\\"\\",\\"targetDate\\":\\"2026-06-29\\",\\"sort\\":\\"best\\",\\"limit\\":2}"
			    }
			  ]
			}
			""");
		when(responsesClient.execute(any())).thenReturn(response);
		when(spotRecommendationTools.searchMarineSpots("surfing", "제주", "", "2026-06-29", "", "best", 2))
			.thenReturn(List.of(new AiSpotSearchResult(
				1L,
				"중문색달해수욕장",
				"surfing",
				"제주",
				LocalDate.of(2026, 6, 29),
				"오전",
				"좋음",
				"맑음",
				"보통",
				3,
				Map.of("waveHeight", 1.2)
			)));

		String content = service.complete("제주 서핑 추천해줘").content();

		assertThat(content).contains("추천할 만한 장소입니다.", "중문색달해수욕장(서핑, 6월 29일 오전)");
		assertThat(content).contains("파고 1.2m");
		assertThat(content).doesNotContain("waveHeight");
		verify(responsesClient, never()).outputText(any());
	}

	@Test
	void 좋은_곳과_피할_곳을_함께_물으면_각각_나눠_안내한다() throws Exception {
		// 전에는 두 결과를 합쳐 앞의 두 곳만 남기고 "피하는 편이 좋은 장소입니다"를 붙여, 가장 좋은 곳을 피하라고 했다.
		aiCalls("best", "worst");
		found("best", spot("협재해변", "매우좋음"), spot("중문해변", "좋음"));
		found("worst", spot("이호테우해변", "매우나쁨"), spot("함덕해변", "나쁨"));

		String content = service.complete("제주 서핑 좋은 곳이랑 피할 곳 알려줘").content();

		assertThat(content).containsSubsequence(
			"추천할 만한 장소입니다.", "협재해변", "피하는 편이 좋은 장소입니다.", "이호테우해변");
		assertThat(content.indexOf("방문 전 최신 예보")).isEqualTo(content.lastIndexOf("방문 전 최신 예보"));
	}

	@Test
	void 추천_목록에_지수가_나쁜_곳을_섞지_않는다() throws Exception {
		aiCalls("best");
		found("best", spot("협재해변", "좋음"), spot("이호테우해변", "매우나쁨"));

		String content = service.complete("제주 서핑 추천해줘").content();

		assertThat(content).contains("추천할 만한 장소입니다.", "협재해변").doesNotContain("이호테우해변");
	}

	@Test
	void 지수가_좋은_곳뿐이면_피하라고_하지_않는다() throws Exception {
		aiCalls("worst");
		found("worst", spot("협재해변", "좋음"), spot("중문해변", "매우좋음"));

		assertThat(service.complete("제주 서핑 피할 곳 알려줘").content())
			.contains("피해야 할 만큼 지수가 나쁜 장소는 없습니다.")
			.doesNotContain("피하는 편이 좋은 장소입니다.");
	}

	@Test
	void 게시글이_많은_순서는_추천이라고_하지_않는다() throws Exception {
		aiCalls("community");
		found("community", spot("이호테우해변", "매우나쁨"), spot("협재해변", "좋음"));

		assertThat(service.complete("제주 서핑 후기 많은 곳 알려줘").content())
			.containsSubsequence("게시글이 많은 장소입니다.", "이호테우해변", "매우나쁨", "협재해변")
			.doesNotContain("추천할 만한");
	}

	@Test
	void 두_지역을_견줘_물으면_한쪽을_추천하면서_추천할_곳이_없다고_하지_않는다() throws Exception {
		when(responsesClient.execute(any())).thenReturn(new ObjectMapper().readTree("""
			{"output":[
			  {"type":"function_call","name":"searchMarineSpots","arguments":"{\\"experience\\":\\"surfing\\",\\"region\\":\\"제주\\",\\"sort\\":\\"best\\"}"},
			  {"type":"function_call","name":"searchMarineSpots","arguments":"{\\"experience\\":\\"surfing\\",\\"region\\":\\"부산\\",\\"sort\\":\\"best\\"}"}
			]}
			"""));
		when(spotRecommendationTools.searchMarineSpots("surfing", "제주", "", "", "", "best", 2)).thenReturn(List.of(spot("중문해변", "좋음")));
		when(spotRecommendationTools.searchMarineSpots("surfing", "부산", "", "", "", "best", 2)).thenReturn(List.of(spot("송정해변", "나쁨")));

		assertThat(service.complete("제주랑 부산 중 서핑하기 좋은 곳은?").content())
			.containsSubsequence("추천할 만한 장소입니다.", "중문해변", "추천할 만큼 지수가 좋지는 않은 장소입니다.", "송정해변")
			.doesNotContain("추천할 장소가 없습니다.");
	}

	private void aiCalls(String... sorts) {
		ObjectMapper mapper = new ObjectMapper();
		var response = mapper.createObjectNode();
		var output = response.putArray("output");
		for (String sort : sorts) {
			output.addObject().put("type", "function_call").put("name", "searchMarineSpots").put("arguments", """
				{"experience":"surfing","region":"제주","keyword":"","targetDate":"2026-06-29","sort":"%s","limit":2}
				""".formatted(sort));
		}
		when(responsesClient.execute(any())).thenReturn(response);
	}

	private void found(String sort, AiSpotSearchResult... spots) {
		when(spotRecommendationTools.searchMarineSpots("surfing", "제주", "", "2026-06-29", "", sort, 2)).thenReturn(List.of(spots));
	}

	private static AiSpotSearchResult spot(String name, String totalIndex) {
		return new AiSpotSearchResult(1L, name, "surfing", "제주", LocalDate.of(2026, 6, 29), "오전", totalIndex,
			"맑음", null, 3, Map.of("waveHeight", 1.2));
	}

	@ParameterizedTest
	@ValueSource(strings = {"내일 해운대에서 수영해도 될까?", "구명조끼는 어떤 걸 골라야 하나요?", "아이들이랑 주말에 갈 만한 곳 추천해줘", "오늘 저녁 해운대 어때?"})
	void 바다_낱말이_없는_긴_질문도_AI에게_묻는다(String question) throws Exception {
		// 전에는 등록한 낱말이 없고 12자가 넘으면 AI 에게 묻지도 않고 "바다 관련 질문만"이라고 답했다.
		JsonNode response = new ObjectMapper().readTree("{\"output\":[]}");
		when(responsesClient.execute(any())).thenReturn(response);
		when(responsesClient.outputText(response)).thenReturn("답변");

		assertThat(service.complete(question).content()).isEqualTo("답변");
	}
}
