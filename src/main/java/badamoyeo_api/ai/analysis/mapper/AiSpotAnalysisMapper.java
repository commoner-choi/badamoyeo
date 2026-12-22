package badamoyeo_api.ai.analysis.mapper;

import java.time.LocalDate;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisRow;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisSaveRequest;
import badamoyeo_api.ai.analysis.dto.AiSpotAnalysisSource;

@Mapper
public interface AiSpotAnalysisMapper {
	/** targetDate 가 없으면 today 부터 가장 가까운 날, timeSlot 이 없으면 그날의 첫 시간대다. */
	AiSpotAnalysisSource findSource(
		@Param("spotId") Long spotId,
		@Param("targetDate") LocalDate targetDate,
		@Param("timeSlot") String timeSlot,
		@Param("today") LocalDate today
	);

	AiSpotAnalysisRow findAnalysis(@Param("forecastId") Long forecastId);

	List<AiSpotAnalysisRow> findFreshAnalyses(@Param("forecastIds") List<Long> forecastIds);

	void upsertAnalysis(AiSpotAnalysisSaveRequest request);
}
