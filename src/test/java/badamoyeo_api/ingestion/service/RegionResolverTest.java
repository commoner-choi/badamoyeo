package badamoyeo_api.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RegionResolverTest {
	private final RegionResolver resolver = new RegionResolver();

	@ParameterizedTest(name = "{0} → {3}")
	@CsvSource({
		"해운대해수욕장, 35.158, 129.160, 부산",
		"송정해수욕장, 35.178, 129.200, 부산",
		"일산해수욕장, 35.497, 129.431, 울산",
		"진하해수욕장, 35.384, 129.345, 울산",
		"영일대해수욕장, 36.061, 129.378, 경북",
		"감포항, 35.806, 129.502, 경북",
		"후포항, 36.679, 129.453, 경북",
		"고래불해수욕장, 36.583, 129.410, 경북",
		"만성리해수욕장, 34.777, 127.744, 전남",
		"남열해돋이해수욕장, 34.571, 127.490, 전남",
		"상주은모래비치, 34.722, 127.987, 경남",
		"학동몽돌해변, 34.773, 128.641, 경남",
		"만리포해수욕장, 36.786, 126.142, 충남",
		"대천해수욕장, 36.305, 126.516, 충남",
		"변산해수욕장, 35.680, 126.531, 전북",
		"을왕리해수욕장, 37.447, 126.372, 인천",
		"제부도, 37.170, 126.620, 경기",
		"맹방해수욕장, 37.400, 129.220, 강원",
		"경포해수욕장, 37.805, 128.908, 강원",
		"저동항, 37.497, 130.910, 경북",
		"협재해수욕장, 33.394, 126.239, 제주",
	})
	void 해변이_실제로_있는_지역을_찾는다(String name, BigDecimal lat, BigDecimal lng, String region) {
		assertThat(resolver.resolve(lat, lng)).isEqualTo(region);
	}

	@Test
	void 우리나라_바다에서_먼_좌표는_지역을_정하지_않는다() {
		assertThat(resolver.resolve(new BigDecimal("35.0"), new BigDecimal("139.7"))).isNull();
		assertThat(resolver.resolve(null, new BigDecimal("126.5"))).isNull();
	}
}
