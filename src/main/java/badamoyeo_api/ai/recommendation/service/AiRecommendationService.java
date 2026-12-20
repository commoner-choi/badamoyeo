package badamoyeo_api.ai.recommendation.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.ai.recommendation.dto.AiRecommendationCandidate;
import badamoyeo_api.ai.recommendation.dto.AiRecommendationItem;
import badamoyeo_api.ai.recommendation.dto.AiRecommendationSaveRequest;
import badamoyeo_api.ai.recommendation.mapper.AiRecommendationMapper;
import badamoyeo_api.spot.dto.Experience;

@Service
public class AiRecommendationService {
	private static final int CANDIDATE_LIMIT = 20;
	private static final int RECOMMENDATION_LIMIT = 6;

	private final AiRecommendationMapper recommendationMapper;
	private final AiRecommendationGenerator recommendationGenerator;
	private final TransactionTemplate transactionTemplate;

	public AiRecommendationService(
		AiRecommendationMapper recommendationMapper,
		AiRecommendationGenerator recommendationGenerator,
		TransactionTemplate transactionTemplate
	) {
		this.recommendationMapper = recommendationMapper;
		this.recommendationGenerator = recommendationGenerator;
		this.transactionTemplate = transactionTemplate;
	}

	public void refresh(String experience, LocalDate forecastDate) {
		refreshAll(experience, forecastDate, false);
	}

	/**
	 * 추천의 근거가 바뀐 날짜만 다시 만든다. AI 사용료를 아끼려고 원래는 추천이 없는 날짜만 만들었는데,
	 * 그러면 예보가 "매우나쁨"으로 바뀐 장소가 예전 이유와 함께 1위로 남았다.
	 * 근거는 후보 장소와 시간대별 종합 지수다. 파고 같은 수치는 수집할 때마다 조금씩 바뀌어 넣지 않는다.
	 */
	public void refreshIfChanged(String experience, LocalDate forecastDate) {
		refreshAll(experience, forecastDate, true);
	}

	private void refreshAll(String experience, LocalDate baseDate, boolean onlyIfChanged) {
		String normalizedExperience = Experience.from(experience).apiValue();
		List<LocalDate> recommendationDates = recommendationMapper.findRecommendationForecastDates(
			normalizedExperience,
			baseDate
		);
		for (LocalDate recommendationDate : recommendationDates) {
			refreshDate(normalizedExperience, recommendationDate, onlyIfChanged);
		}
	}

	private void refreshDate(String experience, LocalDate recommendationDate, boolean onlyIfChanged) {
		List<AiRecommendationCandidate> candidates = recommendationMapper.findCandidates(
			experience,
			recommendationDate,
			CANDIDATE_LIMIT
		);
		if (candidates.isEmpty()) {
			return;
		}
		String fingerprint = fingerprint(candidates);
		if (onlyIfChanged && fingerprint.equals(recommendationMapper.findSourceFingerprint(experience, recommendationDate))) {
			return;
		}

		List<AiRecommendationItem> generated;
		try {
			generated = recommendationGenerator.generate(experience, candidates);
		} catch (ResponseStatusException exception) {
			throw new ResponseStatusException(
				exception.getStatusCode(),
				"AI recommendation failed for experience=%s, forecastDate=%s: %s".formatted(
					experience,
					recommendationDate,
					exception.getReason()
				),
				exception
			);
		}
		List<AiRecommendationSaveRequest> recommendations = validateAndConvert(
			experience,
			recommendationDate,
			candidates,
			generated
		);

		transactionTemplate.executeWithoutResult(status -> {
			recommendationMapper.deleteRecommendations(experience, recommendationDate);
			recommendationMapper.insertRecommendations(recommendations);
			recommendationMapper.updateSourceFingerprint(experience, recommendationDate, fingerprint);
		});
	}

	/** 후보 장소(순서 포함)와 시간대별 종합 지수를 SHA-256 으로 줄인다. */
	static String fingerprint(List<AiRecommendationCandidate> candidates) {
		StringBuilder source = new StringBuilder();
		for (AiRecommendationCandidate candidate : candidates) {
			source.append(candidate.spotId()).append(':');
			List<String> slots = new ArrayList<>();
			if (candidate.forecasts() != null) {
				candidate.forecasts().forEach(forecast -> slots.add(
					forecast.path("timeSlot").asText("") + "=" + forecast.path("totalIndex").asText("")));
			}
			slots.stream().sorted().forEach(slot -> source.append(slot).append(','));
			source.append(';');
		}
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(source.toString().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private List<AiRecommendationSaveRequest> validateAndConvert(
		String experience,
		LocalDate forecastDate,
		List<AiRecommendationCandidate> candidates,
		List<AiRecommendationItem> generated
	) {
		int requiredCount = Math.min(RECOMMENDATION_LIMIT, candidates.size());
		if (generated == null || generated.size() != requiredCount) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI must return " + requiredCount + " recommendations");
		}

		Map<Long, AiRecommendationCandidate> candidatesById = candidates.stream()
			.collect(Collectors.toMap(AiRecommendationCandidate::spotId, Function.identity()));
		Set<Long> spotIds = new HashSet<>();
		Set<Integer> ranks = new HashSet<>();
		LocalDateTime generatedAt = LocalDateTime.now();

		return generated.stream()
			.peek(item -> validateItem(item, requiredCount, candidatesById, spotIds, ranks))
			.sorted(java.util.Comparator.comparingInt(AiRecommendationItem::rank))
			.map(item -> new AiRecommendationSaveRequest(
				experience,
				forecastDate,
				item.spotId(),
				item.rank(),
				item.reason().trim(),
				generatedAt
			))
			.toList();
	}

	private void validateItem(
		AiRecommendationItem item,
		int requiredCount,
		Map<Long, AiRecommendationCandidate> candidatesById,
		Set<Long> spotIds,
		Set<Integer> ranks
	) {
		if (item == null || item.spotId() == null || !candidatesById.containsKey(item.spotId())) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI returned an unknown spot");
		}
		if (!spotIds.add(item.spotId())) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI returned a duplicate spot");
		}
		if (item.rank() < 1 || item.rank() > requiredCount || !ranks.add(item.rank())) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI returned an invalid rank");
		}
		if (item.reason() == null || item.reason().isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI returned an empty recommendation reason");
		}
		if (item.reason().length() > 500) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI recommendation reason is too long");
		}
	}
}
