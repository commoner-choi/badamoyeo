package badamoyeo_api.ai.tool;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.common.DateRange;
import badamoyeo_api.common.LikeKeyword;
import badamoyeo_api.ai.dto.AiSpotSearchCondition;
import badamoyeo_api.ai.dto.AiSpotSearchResult;
import badamoyeo_api.ai.mapper.AiSpotMapper;
import badamoyeo_api.spot.dto.ForecastTimeSlot;

@Component
public class SpotRecommendationTools {
	private static final Set<String> EXPERIENCES = Set.of(
		"seaTravel", "swimming", "mudflat", "scuba", "fishing", "surfing"
	);
	private static final Set<String> SORTS = Set.of("best", "worst", "community");
	private static final Set<String> TIME_SLOTS = Set.of("오전", "오후");
	/** spots.region 에는 짧은 이름이 들어 있다(RegionResolver). "제주도"를 그대로 찾으면 한 곳도 나오지 않는다. */
	private static final Map<String, String> REGION_NAMES = Map.of(
		"충청남도", "충남", "충청북도", "충북", "전라남도", "전남", "전라북도", "전북", "전북특별자치도", "전북",
		"경상남도", "경남", "경상북도", "경북"
	);
	private static final Pattern REGION_SUFFIX = Pattern.compile("^(제주|강원|경기|부산|인천|울산)(도|시|광역시|특별자치도)$");

	private final AiSpotMapper aiSpotMapper;

	private final Clock clock;

	@Autowired
	public SpotRecommendationTools(AiSpotMapper aiSpotMapper) {
		this(aiSpotMapper, Clock.systemDefaultZone());
	}

	SpotRecommendationTools(AiSpotMapper aiSpotMapper, Clock clock) {
		this.aiSpotMapper = aiSpotMapper;
		this.clock = clock;
	}

	/**
	 * 날짜가 없으면 오늘부터 가장 가까운 예보를 찾는다. 지난 예보는 쓰지 않는다. 철이 지나 예보가 끊긴 해변이
	 * 몇 달 전 지수로 추천되던 것을 막는다. 오늘을 물으면 이미 지난 오전 대신 지금 시간대를 본다.
	 */
	public List<AiSpotSearchResult> searchMarineSpots(
		String experience,
		String region,
		String keyword,
		String targetDate,
		String timeSlot,
		String sort,
		int limit
	) {
		LocalDateTime now = LocalDateTime.now(clock);
		String normalizedExperience = normalizeExperience(experience);
		LocalDate date = parseTargetDate(targetDate);
		if (date == null) {
			date = aiSpotMapper.findNearestForecastDate(
				normalizedExperience == null ? EXPERIENCES : List.of(normalizedExperience), now.toLocalDate());
		}
		if (date == null) {
			return List.of();
		}
		return aiSpotMapper.searchSpots(new AiSpotSearchCondition(
			normalizedExperience,
			LikeKeyword.of(shortRegionName(region)),
			LikeKeyword.of(keyword),
			date,
			ForecastTimeSlot.preferred(TIME_SLOTS.contains(timeSlot) ? timeSlot : null, date, now),
			SORTS.contains(sort) ? sort : "best",
			Math.min(Math.max(limit, 1), 10)
		));
	}

	private String normalizeExperience(String experience) {
		String normalized = normalize(experience);
		// Set.of 는 null 을 물어보기만 해도 예외를 던진다.
		return normalized != null && EXPERIENCES.contains(normalized) ? normalized : null;
	}

	private static String shortRegionName(String region) {
		String name = region == null ? "" : region.trim();
		return REGION_NAMES.getOrDefault(name, REGION_SUFFIX.matcher(name).replaceFirst("$1"));
	}

	private String normalize(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	private LocalDate parseTargetDate(String value) {
		String normalized = normalize(value);
		if (normalized == null) {
			return null;
		}
		try {
			return DateRange.require(LocalDate.parse(normalized));
		} catch (DateTimeParseException | ResponseStatusException exception) {
			throw new ResponseStatusException(
				HttpStatus.BAD_GATEWAY,
				"AI generated an invalid targetDate: " + normalized,
				exception
			);
		}
	}
}
