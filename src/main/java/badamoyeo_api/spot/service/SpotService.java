package badamoyeo_api.spot.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import badamoyeo_api.common.DateRange;
import badamoyeo_api.common.LikeKeyword;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisResponse;
import badamoyeo_api.ai.analysis.service.AiSpotAnalysisService;
import badamoyeo_api.common.PageResponse;
import badamoyeo_api.dashboard.dto.MarkerResponse;
import badamoyeo_api.spot.dto.Experience;
import badamoyeo_api.spot.dto.ExperienceCountResponse;
import badamoyeo_api.spot.dto.ForecastTimeSlot;
import badamoyeo_api.spot.dto.SpotCardResponse;
import badamoyeo_api.spot.dto.SpotCardRow;
import badamoyeo_api.spot.dto.SpotDetailResponse;
import badamoyeo_api.spot.dto.SpotDetailRow;
import badamoyeo_api.spot.dto.SpotForecastResponse;
import badamoyeo_api.spot.dto.SpotForecastAiAnalysisResponse;
import badamoyeo_api.spot.dto.SpotForecastRow;
import badamoyeo_api.spot.dto.SpotSearchCondition;
import badamoyeo_api.spot.mapper.SpotMapper;

@Service
public class SpotService {
	private final SpotMapper spotMapper;
	private final AiSpotAnalysisService analysisService;

	public SpotService(SpotMapper spotMapper, AiSpotAnalysisService analysisService) {
		this.spotMapper = spotMapper;
		this.analysisService = analysisService;
	}

	public List<MarkerResponse> findMarkers(String experience, LocalDate targetDate, String timeSlot) {
		return spotMapper.findMarkers(
			Experience.from(experience).apiValue(),
			DateRange.orToday(targetDate),
			ForecastTimeSlot.normalize(timeSlot)
		);
	}

	public PageResponse<SpotCardResponse> findSpots(String experience, String sort, LocalDate targetDate, String timeSlot, String region,
		String keyword, int page, int pageSize, Double userLat, Double userLng, Long userId) {
		int currentPage = Math.max(page, 1);
		int size = Math.min(Math.max(pageSize, 1), 100);
		LocalDate date = DateRange.orToday(targetDate);
		SpotSearchCondition condition = condition(experience, sort, date, timeSlot, region, keyword, size, PageResponse.offset(currentPage, size), userLat, userLng, userId);
		List<SpotCardResponse> items = attachForecasts(spotMapper.findSpotCards(condition), date);
		long totalCount = spotMapper.countSpotCards(condition);
		return PageResponse.of(items, currentPage, size, totalCount);
	}

	public List<SpotCardResponse> findTopSpots(String experience, String sort, LocalDate targetDate, String timeSlot, int limit,
		Double userLat, Double userLng, Long userId) {
		int size = Math.min(Math.max(limit, 1), 100);
		LocalDate date = DateRange.orToday(targetDate);
		return attachForecasts(
			spotMapper.findSpotCards(condition(experience, sort, date, timeSlot, null, null, size, 0, userLat, userLng, userId)),
			date
		);
	}

	public long countSpots(String experience, LocalDate targetDate) {
		return spotMapper.countSpotCards(condition(experience, "index", DateRange.orToday(targetDate), null, null, null, 1, 0, null, null, null));
	}

	/** 검색어가 어느 체험에 몇 곳 있는지. 목록 검색은 체험 하나 안에서만 찾기 때문에 화면이 갈 곳을 고르는 데 쓴다. */
	public List<ExperienceCountResponse> searchSummary(String keyword) {
		String trimmed = keyword == null ? "" : keyword.trim();
		if (trimmed.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색어를 입력해 주세요.");
		}
		if (trimmed.length() > 50) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색어는 50자까지 입력할 수 있습니다.");
		}
		return spotMapper.countSpotsByExperience(LikeKeyword.of(trimmed));
	}

	public SpotDetailResponse findSpotDetail(Long spotId, LocalDate targetDate, Long userId) {
		LocalDate date = DateRange.orToday(targetDate);
		SpotDetailRow detail = spotMapper.findSpotDetail(spotId, date, userId);
		if (detail == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "장소를 찾을 수 없습니다.");
		}
		List<SpotForecastRow> forecastRows = spotMapper.findSpotForecasts(List.of(spotId), date, null);
		Map<Long, AiSpotAnalysisResponse> analysesByForecastId = analysisService.findFreshAnalysesByForecastIds(
			forecastRows.stream().map(SpotForecastRow::forecastId).toList()
		);
		List<SpotForecastResponse> forecasts = forecastRows
			.stream()
			.map(row -> row.toResponse(toSpotAnalysis(analysesByForecastId.get(row.forecastId()))))
			.toList();
		return detail.toResponse(forecasts);
	}

	public List<SpotCardResponse> attachForecasts(List<SpotCardRow> rows, LocalDate targetDate) {
		return attachForecasts(rows, targetDate, null);
	}

	public List<SpotCardResponse> attachForecasts(
		List<SpotCardRow> rows,
		LocalDate targetDate,
		String timeSlot
	) {
		if (rows.isEmpty()) {
			return List.of();
		}
		List<Long> spotIds = rows.stream().map(SpotCardRow::spotId).toList();
		Map<Long, List<SpotForecastRow>> forecastRowsBySpot = spotMapper.findSpotForecasts(
				spotIds,
				targetDate,
				ForecastTimeSlot.normalize(timeSlot)
			)
			.stream()
			.collect(Collectors.groupingBy(SpotForecastRow::spotId));
		return rows.stream()
			.map(row -> row.toResponse(
				forecastRowsBySpot.getOrDefault(row.spotId(), List.of())
					.stream()
					.map(SpotForecastRow::toResponse)
					.toList()
			))
			.toList();
	}

	@Transactional
	public void addFavorite(Long spotId, Long userId) {
		requireUser(userId);
		requireActiveSpot(spotId);
		spotMapper.insertFavorite(spotId, userId);
	}

	@Transactional
	public void removeFavorite(Long spotId, Long userId) {
		requireUser(userId);
		requireActiveSpot(spotId);
		spotMapper.deleteFavorite(spotId, userId);
	}

	private SpotSearchCondition condition(String experience, String sort, LocalDate targetDate, String timeSlot, String region,
		String keyword, int limit, int offset, Double userLat, Double userLng, Long userId) {
		requireCoordinate(userLat, 90);
		requireCoordinate(userLng, 180);
		return new SpotSearchCondition(
			Experience.from(experience).apiValue(),
			normalizeSort(sort),
			targetDate,
			ForecastTimeSlot.preferred(timeSlot, targetDate, LocalDateTime.now()),
			normalizeRegion(region),
			LikeKeyword.of(keyword),
			userLat,
			userLng,
			userId,
			limit,
			offset
		);
	}

	/** NaN, Infinity 도 숫자로 읽히지만 SQL 에는 넣을 수 없다. NaN 은 모든 비교가 거짓이라 "범위 안인가"를 뒤집어 묻는다. */
	private static void requireCoordinate(Double value, double max) {
		if (value != null && !(Math.abs(value) <= max)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "위치가 올바르지 않습니다.");
		}
	}

	private String normalizeRegion(String region) {
		if (region == null || region.isBlank() || "전체".equals(region)) {
			return null;
		}
		return region.trim();
	}

	private String normalizeSort(String sort) {
		if (sort == null || sort.isBlank()) {
			return "index";
		}
		if (!List.of("index", "community", "nearby", "ai").contains(sort)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 정렬입니다: " + sort);
		}
		return sort;
	}

	private SpotForecastAiAnalysisResponse toSpotAnalysis(AiSpotAnalysisResponse analysis) {
		if (analysis == null) {
			return null;
		}
		return new SpotForecastAiAnalysisResponse(
			analysis.recommended(),
			analysis.recommendationReason()
		);
	}

	private void requireUser(Long userId) {
		if (userId == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}
	}

	private void requireActiveSpot(Long spotId) {
		if (!spotMapper.existsActiveSpot(spotId)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "장소를 찾을 수 없습니다.");
		}
	}
}
