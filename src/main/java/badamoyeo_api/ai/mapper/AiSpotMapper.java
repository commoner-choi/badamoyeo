package badamoyeo_api.ai.mapper;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import badamoyeo_api.ai.dto.AiSpotSearchCondition;
import badamoyeo_api.ai.dto.AiSpotSearchResult;

@Mapper
public interface AiSpotMapper {
	/** 없으면 null. */
	LocalDate findNearestForecastDate(@Param("experiences") Collection<String> experiences, @Param("today") LocalDate today);

	List<AiSpotSearchResult> searchSpots(AiSpotSearchCondition condition);
}
