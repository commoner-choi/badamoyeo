package badamoyeo_api;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 모든 빈을 실제로 조립해 서버가 뜨는지 확인한다. 생성자를 직접 호출하는 단위 테스트는 조립 실패를 잡지 못한다.
 * DB 연결은 첫 쿼리 때 맺으므로 MySQL 없이 돈다. 외부 API 를 부르지 않도록 키를 비우고 수집을 끈다.
 */
@SpringBootTest(properties = {
	"JWT_SECRET=test-only-secret-0123456789-abcdefghij",
	"OPENAI_API_KEY=",
	"OPENAPI_MARINE_SERVICE_KEY=",
	"openapi.marine.ingestion.enabled=false",
	"openapi.marine.ingestion.run-on-startup=false"
})
class ApiApplicationTests {

	@Test
	void 서버가_뜬다() {
	}

}
