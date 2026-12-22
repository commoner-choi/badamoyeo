package badamoyeo_api.ai.analysis.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

public record AiSpotAnalysisSource(
	Long spotId,
	Long forecastId,
	String experience,
	String spotName,
	String region,
	LocalDate forecastDate,
	String timeSlot,
	String totalIndex,
	String weather,
	String tide,
	Map<String, Object> metrics,
	LocalDateTime forecastUpdatedAt
) {
	/** 챗봇과 같은 기준이다. "보통"은 갈 수는 있어도 추천하지는 않는다. */
	public boolean recommended() {
		return "매우좋음".equals(totalIndex) || "좋음".equals(totalIndex);
	}
}
