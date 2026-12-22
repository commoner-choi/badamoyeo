package badamoyeo_api.auth.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import badamoyeo_api.auth.dto.EmailCodeRow;
import badamoyeo_api.auth.dto.EmailCodeState;

@Mapper
public interface EmailCodeMapper {
	/** 새 번호를 보내기 전에 같은 이메일·용도로 받은 번호를 모두 무효로 만든다. */
	void supersede(@Param("email") String email, @Param("purpose") String purpose, @Param("now") LocalDateTime now);

	void insert(@Param("email") String email, @Param("purpose") String purpose, @Param("codeHash") String codeHash,
		@Param("createdAt") LocalDateTime createdAt, @Param("expiresAt") LocalDateTime expiresAt);

	EmailCodeRow findLatestUnused(@Param("email") String email, @Param("purpose") String purpose);

	/** 번호 줄을 잠그고 상태를 읽는다. 줄이 없으면 null 이다. */
	EmailCodeState lockState(@Param("id") Long id);

	void increaseAttempts(@Param("id") Long id);

	/** 아직 쓰이지 않았을 때만 쓴 것으로 표시한다. 동시에 같은 번호로 보내도 하나만 1을 받는다. */
	int consume(@Param("id") Long id, @Param("now") LocalDateTime now);

	int deleteFinished(@Param("now") LocalDateTime now, @Param("limit") int limit);
}
