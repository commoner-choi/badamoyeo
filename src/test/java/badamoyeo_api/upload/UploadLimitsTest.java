package badamoyeo_api.upload;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/**
 * 화면은 글 하나의 사진을 한 요청에 모두 올린다. 요청 한도가 "장당 한도 x 장 수"보다 작으면
 * 한 장 한 장은 한도 안인데도 요청이 통째로 거절된다. 전에는 5MB x 5장에 요청 한도가 20MB 였다.
 */
class UploadLimitsTest {
	@Test
	void 한도까지_찬_사진을_최대_장_수만큼_한_번에_올릴_수_있다() throws Exception {
		Properties properties = new Properties();
		try (InputStream input = getClass().getResourceAsStream("/application.properties")) {
			properties.load(input);
		}
		long perFile = DataSize.parse(properties.getProperty("spring.servlet.multipart.max-file-size")).toBytes();
		long perRequest = DataSize.parse(properties.getProperty("spring.servlet.multipart.max-request-size")).toBytes();
		String count = properties.getProperty("app.post.max-image-count");
		int maxImages = Integer.parseInt(count.replaceAll("^\\$\\{[^:]+:(\\d+)}$", "$1"));

		assertThat(perRequest).isGreaterThan(perFile * maxImages);
	}
}
