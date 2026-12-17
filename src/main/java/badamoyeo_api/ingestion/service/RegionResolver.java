package badamoyeo_api.ingestion.service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

/**
 * 예보 API 는 좌표만 주므로 가장 가까운 기준 지점의 지역을 쓴다.
 * 위도·경도 사각형으로 나누면 해안선이 비스듬해 포항과 울산이 부산에, 여수가 경남에 들어간다.
 * 기준 지점은 시·군 중심의 대략적인 좌표라 두 지역의 경계 바로 옆은 틀릴 수 있다.
 */
@Component
public class RegionResolver {
	/** 위도 기준 약 80km. 이보다 멀면 우리나라 해안으로 보지 않는다. */
	private static final double MAX_DISTANCE_DEGREES = 0.7;

	private static final List<ReferencePoint> REFERENCE_POINTS = List.of(
		new ReferencePoint("인천", 37.97, 124.72), // 백령도
		new ReferencePoint("인천", 37.75, 126.45), // 강화
		new ReferencePoint("인천", 37.45, 126.40), // 영종도
		new ReferencePoint("인천", 37.23, 126.13), // 덕적도
		new ReferencePoint("인천", 37.25, 126.47), // 영흥도
		new ReferencePoint("경기", 37.35, 126.69), // 시흥
		new ReferencePoint("경기", 37.24, 126.58), // 대부도
		new ReferencePoint("경기", 37.16, 126.64), // 화성
		new ReferencePoint("충남", 36.99, 126.65), // 당진
		new ReferencePoint("충남", 36.78, 126.20), // 태안
		new ReferencePoint("충남", 36.51, 126.34), // 안면도
		new ReferencePoint("충남", 36.33, 126.52), // 보령
		new ReferencePoint("충남", 36.10, 126.62), // 서천
		new ReferencePoint("전북", 35.97, 126.62), // 군산
		new ReferencePoint("전북", 35.81, 126.41), // 선유도
		new ReferencePoint("전북", 35.63, 126.48), // 부안
		new ReferencePoint("전북", 35.50, 126.50), // 고창
		new ReferencePoint("전남", 35.33, 126.38), // 영광
		new ReferencePoint("전남", 34.83, 126.10), // 신안
		new ReferencePoint("전남", 34.68, 125.43), // 흑산도
		new ReferencePoint("전남", 34.80, 126.39), // 목포
		new ReferencePoint("전남", 34.43, 126.20), // 진도
		new ReferencePoint("전남", 34.40, 126.53), // 해남
		new ReferencePoint("전남", 34.32, 126.75), // 완도
		new ReferencePoint("전남", 34.70, 127.08), // 보성
		new ReferencePoint("전남", 34.55, 127.35), // 고흥
		new ReferencePoint("전남", 34.74, 127.74), // 여수
		new ReferencePoint("전남", 34.03, 127.31), // 거문도
		new ReferencePoint("경남", 34.80, 127.92), // 남해
		new ReferencePoint("경남", 34.99, 128.06), // 사천
		new ReferencePoint("경남", 34.95, 128.32), // 고성
		new ReferencePoint("경남", 34.80, 128.43), // 통영
		new ReferencePoint("경남", 34.63, 128.26), // 욕지도
		new ReferencePoint("경남", 34.82, 128.66), // 거제
		new ReferencePoint("경남", 35.12, 128.68), // 창원
		new ReferencePoint("부산", 35.05, 128.97), // 다대포
		new ReferencePoint("부산", 35.16, 129.16), // 해운대
		new ReferencePoint("부산", 35.25, 129.22), // 기장
		new ReferencePoint("울산", 35.36, 129.35), // 울주
		new ReferencePoint("울산", 35.50, 129.42), // 울산 동구
		new ReferencePoint("경북", 35.80, 129.50), // 경주
		new ReferencePoint("경북", 36.06, 129.42), // 포항
		new ReferencePoint("경북", 36.43, 129.43), // 영덕
		new ReferencePoint("경북", 36.68, 129.45), // 울진 후포
		new ReferencePoint("경북", 36.99, 129.41), // 울진
		new ReferencePoint("경북", 37.50, 130.87), // 울릉도
		new ReferencePoint("경북", 37.24, 131.87), // 독도
		new ReferencePoint("강원", 37.25, 129.33), // 삼척 원덕
		new ReferencePoint("강원", 37.43, 129.18), // 삼척
		new ReferencePoint("강원", 37.52, 129.12), // 동해
		new ReferencePoint("강원", 37.79, 128.92), // 강릉
		new ReferencePoint("강원", 38.04, 128.68), // 양양
		new ReferencePoint("강원", 38.20, 128.60), // 속초
		new ReferencePoint("강원", 38.42, 128.46), // 고성
		new ReferencePoint("제주", 33.52, 126.53), // 제주시
		new ReferencePoint("제주", 33.40, 126.25), // 한림
		new ReferencePoint("제주", 33.21, 126.26), // 대정
		new ReferencePoint("제주", 33.24, 126.56), // 서귀포
		new ReferencePoint("제주", 33.46, 126.93), // 성산
		new ReferencePoint("제주", 33.95, 126.32) // 추자도
	);

	public String resolve(BigDecimal lat, BigDecimal lng) {
		if (lat == null || lng == null) {
			return null;
		}
		double latitude = lat.doubleValue();
		double longitude = lng.doubleValue();
		ReferencePoint nearest = REFERENCE_POINTS.stream()
			.min(Comparator.comparingDouble(point -> point.distanceDegrees(latitude, longitude)))
			.orElseThrow();
		return nearest.distanceDegrees(latitude, longitude) <= MAX_DISTANCE_DEGREES ? nearest.region() : null;
	}

	private record ReferencePoint(String region, double lat, double lng) {
		private double distanceDegrees(double otherLat, double otherLng) {
			return Math.hypot(lat - otherLat, (lng - otherLng) * Math.cos(Math.toRadians(otherLat)));
		}
	}
}
