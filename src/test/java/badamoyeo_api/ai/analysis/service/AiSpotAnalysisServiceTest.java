package badamoyeo_api.ai.analysis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisContent;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisResponse;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisRow;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisSaveRequest;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisSource;
import badamoyeo_api.ai.analysis.mapper.AiSpotAnalysisMapper;

class AiSpotAnalysisServiceTest {
	private final AiSpotAnalysisMapper mapper = Mockito.mock(AiSpotAnalysisMapper.class);
	private final AiSpotAnalysisGenerator generator = Mockito.mock(AiSpotAnalysisGenerator.class);
	private final AiSpotAnalysisService service = new AiSpotAnalysisService(mapper, generator);

	@Test
	void returnsCachedAnalysisWhenForecastHasNotChanged() {
		LocalDateTime updatedAt = LocalDateTime.of(2026, 6, 23, 9, 10);
		AiSpotAnalysisSource source = source(updatedAt);
		AiSpotAnalysisRow cached = new AiSpotAnalysisRow(
			1L, 10L, "surfing", "중문", LocalDate.of(2026, 6, 23), "오전", "좋음",
			true, "파고가 안정적이어서 추천할 수 있습니다.", updatedAt,
			LocalDateTime.of(2026, 6, 23, 9, 11)
		);
		when(mapper.findSource(eq(1L), any(), any(), any())).thenReturn(source);
		when(mapper.findAnalysis(10L)).thenReturn(cached);

		AiSpotAnalysisResponse response = service.findOrCreate(1L, null, null, () -> { });

		assertThat(response.recommended()).isTrue();
		assertThat(response.recommendationReason()).contains("파고");
		verify(generator, never()).generate(source);
		verify(mapper, never()).upsertAnalysis(Mockito.any());
	}

	@Test
	void regeneratesAnalysisWhenForecastWasUpdated() {
		LocalDateTime updatedAt = LocalDateTime.of(2026, 6, 23, 15, 10);
		AiSpotAnalysisSource source = source(updatedAt);
		AiSpotAnalysisRow stale = new AiSpotAnalysisRow(
			1L, 10L, "surfing", "중문", LocalDate.of(2026, 6, 23), "오전", "보통",
			false, "이전 근거",
			updatedAt.minusHours(6), updatedAt.minusHours(6)
		);
		AiSpotAnalysisContent generated = new AiSpotAnalysisContent("파고와 풍속이 안정적이어서 추천합니다."
		);
		when(mapper.findSource(eq(1L), any(), any(), any())).thenReturn(source);
		when(mapper.findAnalysis(10L)).thenReturn(stale);
		when(generator.generate(source)).thenReturn(generated);

		AiSpotAnalysisResponse response = service.findOrCreate(1L, null, null, () -> { });

		assertThat(response.recommendationReason()).contains("파고");
		verify(mapper).upsertAnalysis(Mockito.any(AiSpotAnalysisSaveRequest.class));
	}

	@Test
	void 같은_예보를_동시에_열면_AI는_한_번만_부르고_결과를_나눠_쓴다() throws Exception {
		// 예보가 갱신된 직후 여러 사람이 같은 장소를 열면, 전에는 캐시가 비어 있어 모두가 AI 를 따로 불렀다.
		AiSpotAnalysisSource source = source(LocalDateTime.of(2026, 6, 23, 15, 10));
		when(mapper.findSource(eq(1L), any(), any(), any())).thenReturn(source);
		CountDownLatch release = new CountDownLatch(1);
		AtomicInteger calls = new AtomicInteger();
		when(generator.generate(source)).thenAnswer(invocation -> {
			calls.incrementAndGet();
			release.await(5, TimeUnit.SECONDS);
			return new AiSpotAnalysisContent("파고가 안정적입니다.");
		});
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<AiSpotAnalysisResponse> first = pool.submit(() -> service.findOrCreate(1L, null, null, () -> { }));
			waitUntil(() -> calls.get() == 1);
			Future<AiSpotAnalysisResponse> second = pool.submit(() -> service.findOrCreate(1L, null, null, () -> { }));
			Thread.sleep(300);
			release.countDown();

			assertThat(first.get(5, TimeUnit.SECONDS).recommendationReason()).isEqualTo("파고가 안정적입니다.");
			assertThat(second.get(5, TimeUnit.SECONDS).recommendationReason()).isEqualTo("파고가 안정적입니다.");
			assertThat(calls.get()).isEqualTo(1);
			verify(mapper, times(1)).upsertAnalysis(Mockito.any());
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	void AI가_실패하면_기다리던_요청도_같은_오류를_받고_다음_요청은_다시_부른다() throws Exception {
		AiSpotAnalysisSource source = source(LocalDateTime.of(2026, 6, 23, 15, 10));
		when(mapper.findSource(eq(1L), any(), any(), any())).thenReturn(source);
		CountDownLatch release = new CountDownLatch(1);
		AtomicInteger calls = new AtomicInteger();
		when(generator.generate(source)).thenAnswer(invocation -> {
			if (calls.incrementAndGet() == 1) {
				release.await(5, TimeUnit.SECONDS);
				throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI failed");
			}
			return new AiSpotAnalysisContent("바람이 강합니다.");
		});
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<AiSpotAnalysisResponse> first = pool.submit(() -> service.findOrCreate(1L, null, null, () -> { }));
			waitUntil(() -> calls.get() == 1);
			Future<AiSpotAnalysisResponse> second = pool.submit(() -> service.findOrCreate(1L, null, null, () -> { }));
			Thread.sleep(300);
			release.countDown();

			assertThatThrownBy(() -> first.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ResponseStatusException.class);
			assertThatThrownBy(() -> second.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ResponseStatusException.class);
			assertThat(calls.get()).isEqualTo(1);
		} finally {
			pool.shutdownNow();
		}

		assertThat(service.findOrCreate(1L, null, null, () -> { }).recommendationReason()).isEqualTo("바람이 강합니다.");
		assertThat(calls.get()).isEqualTo(2);
	}

	private static void waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("기다린 조건이 5초 안에 이뤄지지 않았습니다.");
			}
			Thread.sleep(10);
		}
	}

	private AiSpotAnalysisSource source(LocalDateTime updatedAt) {
		return new AiSpotAnalysisSource(
			1L, 10L, "surfing", "중문", "제주", LocalDate.of(2026, 6, 23),
			"오전", "좋음", "맑음", null, Map.of("waveHeight", 1.2), updatedAt
		);
	}
}
