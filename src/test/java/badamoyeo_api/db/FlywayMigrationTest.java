package badamoyeo_api.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 빈 DB, Flyway 를 쓰기 전부터 있던 DB 를 서버가 각각 어떻게 다루는지 실제 MySQL 8.4 에서 확인한다. */
@Testcontainers
class FlywayMigrationTest {
	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

	private JdbcTemplate jdbc;

	@BeforeEach
	void emptyDatabase() {
		flyway().cleanDisabled(false).load().clean();
		jdbc = new JdbcTemplate(dataSource());
	}

	@Test
	void createsEveryTableOnAnEmptyDatabaseAndDoesNothingTheSecondTime() {
		assertThat(flyway().load().migrate().migrationsExecuted).isPositive();
		assertThat(tableCount()).isGreaterThan(10);
		assertThat(flyway().load().migrate().migrationsExecuted).isZero();
	}

	/** 변경 SQL 을 빠뜨린 DB 일 수도 있으므로 알아서 맞다고 넘기지 않는다. */
	@Test
	void refusesADatabaseThatWasBuiltByHand() {
		jdbc.execute("CREATE TABLE users (id bigint PRIMARY KEY)");

		assertThatThrownBy(() -> flyway().load().migrate()).isInstanceOf(FlywayException.class);
		assertThat(tableCount()).isEqualTo(1);
	}

	@Test
	void adoptsADatabaseBuiltByHandWithoutTouchingItsRowsWhenAsked() {
		flyway().load().migrate();
		jdbc.execute("DROP TABLE flyway_schema_history");
		jdbc.update("INSERT INTO users (email, nickname) VALUES ('old@example.test', '기존회원')");

		flyway().baselineOnMigrate(true).load().migrate();

		assertThat(jdbc.queryForObject("SELECT nickname FROM users", String.class)).isEqualTo("기존회원");
		assertThat(jdbc.queryForObject("SELECT type FROM flyway_schema_history WHERE version = '1'", String.class))
			.isEqualTo("BASELINE");
	}

	private int tableCount() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()", Integer.class);
	}

	private static FluentConfiguration flyway() {
		return Flyway.configure().dataSource(dataSource()).locations("classpath:db/migration");
	}

	private static DriverManagerDataSource dataSource() {
		return new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
	}
}
