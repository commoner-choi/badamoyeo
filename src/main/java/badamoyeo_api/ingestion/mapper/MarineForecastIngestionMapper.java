package badamoyeo_api.ingestion.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Mapper;

import badamoyeo_api.ingestion.dto.ForecastUpsertRequest;
import badamoyeo_api.ingestion.dto.SpotIdLookup;
import badamoyeo_api.ingestion.dto.SpotUpsertRequest;

@Mapper
public interface MarineForecastIngestionMapper {
	void upsertSpots(@Param("spots") List<SpotUpsertRequest> spots);

	List<SpotIdLookup> findSpotIds(@Param("spots") List<SpotUpsertRequest> spots);

	void upsertForecasts(@Param("forecasts") List<ForecastUpsertRequest> forecasts);
}
