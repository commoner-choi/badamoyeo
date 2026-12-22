package badamoyeo_api.ai.analysis.controller;

import java.time.LocalDate;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisResponse;
import badamoyeo_api.ai.analysis.service.AiSpotAnalysisService;
import badamoyeo_api.ai.config.AiRateLimitConfig;
import badamoyeo_api.auth.dto.AuthUser;
import badamoyeo_api.common.RequestRateLimiter;
import badamoyeo_api.common.TooManyRequestsException;

@RestController
public class AiSpotAnalysisController {
	private final AiSpotAnalysisService analysisService;
	private final RequestRateLimiter analysisRateLimiter;

	public AiSpotAnalysisController(AiSpotAnalysisService analysisService,
		@Qualifier("analysisRateLimiter") RequestRateLimiter analysisRateLimiter) {
		this.analysisService = analysisService;
		this.analysisRateLimiter = analysisRateLimiter;
	}

	@GetMapping("/spots/{spotId}/ai-analysis")
	public AiSpotAnalysisResponse analysis(
		@AuthenticationPrincipal AuthUser authUser,
		HttpServletRequest httpRequest,
		@PathVariable Long spotId,
		@RequestParam(required = false)
		@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate targetDate,
		@RequestParam(required = false) String timeSlot
	) {
		String clientKey = AiRateLimitConfig.clientKey(authUser, httpRequest);
		return analysisService.findOrCreate(spotId, targetDate, timeSlot, () ->
			analysisRateLimiter.tryAcquire(clientKey).ifPresent(retryAfter -> {
				throw new TooManyRequestsException("AI 분석을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요.", retryAfter);
			}));
	}
}
