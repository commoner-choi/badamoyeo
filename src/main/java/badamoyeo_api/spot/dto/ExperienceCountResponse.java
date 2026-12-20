package badamoyeo_api.spot.dto;

/** 검색어에 맞는 장소가 그 체험에 몇 곳 있는지 */
public record ExperienceCountResponse(
	String experience,
	long count
) {
}
