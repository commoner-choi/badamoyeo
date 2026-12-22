package badamoyeo_api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.zaxxer.hikari.HikariDataSource;

import badamoyeo_api.support.ApiIntegrationTest;

/**
 * DB 가 꺼지면 요청은 커넥션을 얻으려고 기다린다. 기본값 30초를 쓰면 기다리는 요청이 톰캣 스레드를 모두 차지해,
 * DB 와 상관없는 liveness 까지 막힌다. 커넥션을 모두 빌려 가 같은 상황을 만든다.
 */
class ConnectionWaitApiTest extends ApiIntegrationTest {
	@Autowired
	private HikariDataSource dataSource;

	@Test
	void 커넥션을_얻지_못하면_30초를_기다리지_않고_답한다() throws Exception {
		List<Connection> borrowed = new ArrayList<>();
		try {
			for (int i = 0; i < dataSource.getMaximumPoolSize(); i++) {
				borrowed.add(dataSource.getConnection());
			}
			long started = System.nanoTime();
			mockMvc.perform(get("/posts")).andExpect(status().is5xxServerError());
			assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
		} finally {
			for (Connection connection : borrowed) {
				connection.close();
			}
		}
	}
}
