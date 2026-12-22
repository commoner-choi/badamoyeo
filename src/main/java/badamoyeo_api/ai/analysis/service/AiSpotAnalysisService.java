package badamoyeo_api.ai.analysis.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisContent;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisResponse;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisRow;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisSaveRequest;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisSource;
import badamoyeo_api.ai.analysis.mapper.AiSpotAnalysisMapper;
import badamoyeo_api.common.DateRange;
import badamoyeo_api.spot.dto.ForecastTimeSlot;

@Service
public class AiSpotAnalysisService {
	private final AiSpotAnalysisMapper analysisMapper;
	private final AiSpotAnalysisGenerator analysisGenerator;
	/**
	 * 지금 AI 가 만들고 있는 분석(예보 id 와 예보 갱신 시각별). 같은 예보를 동시에 열면 뒤 요청은 AI 를 다시 부르지 않고
	 * 앞 요청의 결과를 기다린다(single-flight). 서버 한 대 안에서만 막으며, 여러 대면 대수만큼 부를 수 있다.
	 */
	private final ConcurrentHashMap<String, CompletableFuture<AiSpotAnalysisResponse>> inFlight = new ConcurrentHashMap<>();

	public AiSpotAnalysisService(
		AiSpotAnalysisMapper analysisMapper,
		AiSpotAnalysisGenerator analysisGenerator
	) {
		this.analysisMapper = analysisMapper;
		this.analysisGenerator = analysisGenerator;
	}

	/**
	 * @param beforeAiCall 저장된 분석도, 지금 만들고 있는 분석도 없어 AI 를 새로 불러야 할 때만 실행된다. 요청 한도를
	 *                     넘었으면 여기서 예외를 던진다. 자리를 잡기 전에 실행하므로 이 예외가 기다리는 다른 사람에게 가지 않는다.
	 */
	public AiSpotAnalysisResponse findOrCreate(Long spotId, LocalDate targetDate, String timeSlot, Runnable beforeAiCall) {
		AiSpotAnalysisSource source = analysisMapper.findSource(spotId, DateRange.require(targetDate),
			ForecastTimeSlot.normalize(timeSlot), LocalDate.now());
		if (source == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "해당 날짜의 예보를 찾을 수 없습니다.");
		}
		return findOrCreate(source, beforeAiCall);
	}

	public Map<Long, AiSpotAnalysisResponse> findFreshAnalysesByForecastIds(List<Long> forecastIds) {
		if (forecastIds == null || forecastIds.isEmpty()) {
			return Map.of();
		}
		return analysisMapper.findFreshAnalyses(forecastIds).stream()
			.map(this::toResponse)
			.collect(Collectors.toMap(AiSpotAnalysisResponse::forecastId, Function.identity()));
	}

	private AiSpotAnalysisResponse findOrCreate(AiSpotAnalysisSource source, Runnable beforeAiCall) {
		AiSpotAnalysisRow cached = analysisMapper.findAnalysis(source.forecastId());
		if (isFresh(cached, source)) {
			return toResponse(cached);
		}

		String key = source.forecastId() + "@" + source.forecastUpdatedAt();
		CompletableFuture<AiSpotAnalysisResponse> running = inFlight.get(key);
		if (running != null) {
			return await(running);
		}
		beforeAiCall.run();
		CompletableFuture<AiSpotAnalysisResponse> mine = new CompletableFuture<>();
		running = inFlight.putIfAbsent(key, mine);
		if (running != null) {
			return await(running);
		}
		try {
			// 캐시를 본 뒤 앞 요청이 막 끝냈을 수 있다. 자리를 잡은 뒤 한 번 더 본다.
			AiSpotAnalysisRow saved = analysisMapper.findAnalysis(source.forecastId());
			AiSpotAnalysisResponse created = isFresh(saved, source) ? toResponse(saved) : generateAndSave(source);
			mine.complete(created);
			return created;
		} catch (RuntimeException exception) {
			// 기다리던 요청도 같은 오류를 받는다. 실패는 남겨 두지 않아 다음 요청은 다시 AI 를 부른다.
			mine.completeExceptionally(exception);
			throw exception;
		} finally {
			inFlight.remove(key, mine);
		}
	}

	private static boolean isFresh(AiSpotAnalysisRow row, AiSpotAnalysisSource source) {
		return row != null && source.forecastUpdatedAt().equals(row.sourceForecastUpdatedAt());
	}

	private static AiSpotAnalysisResponse await(CompletableFuture<AiSpotAnalysisResponse> running) {
		try {
			return running.join();
		} catch (CompletionException exception) {
			if (exception.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw exception;
		}
	}

	/** 추천 여부는 서버가 종합지수로 정하고 AI 는 이유만 쓴다. AI 에게 맡기면 "매우나쁨"인 곳도 추천으로 저장될 수 있다. */
	private AiSpotAnalysisResponse generateAndSave(AiSpotAnalysisSource source) {
		boolean recommended = source.recommended();
		AiSpotAnalysisContent generated = validate(analysisGenerator.generate(source));
		LocalDateTime generatedAt = LocalDateTime.now();
		analysisMapper.upsertAnalysis(new AiSpotAnalysisSaveRequest(
			source.spotId(),
			source.forecastId(),
			recommended,
			generated.recommendationReason().trim(),
			source.forecastUpdatedAt(),
			generatedAt
		));

		return new AiSpotAnalysisResponse(
			source.spotId(),
			source.forecastId(),
			source.experience(),
			source.spotName(),
			source.forecastDate(),
			source.timeSlot(),
			source.totalIndex(),
			recommended,
			generated.recommendationReason().trim(),
			generatedAt
		);
	}

	private AiSpotAnalysisContent validate(AiSpotAnalysisContent content) {
		if (content == null
			|| isBlank(content.recommendationReason())
			|| content.recommendationReason().length() > 200) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI returned an invalid spot analysis");
		}
		return content;
	}

	private boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private AiSpotAnalysisResponse toResponse(AiSpotAnalysisRow row) {
		return new AiSpotAnalysisResponse(
			row.spotId(),
			row.forecastId(),
			row.experience(),
			row.spotName(),
			row.forecastDate(),
			row.timeSlot(),
			row.totalIndex(),
			Boolean.TRUE.equals(row.recommended()),
			row.recommendationReason(),
			row.generatedAt()
		);
	}
}
