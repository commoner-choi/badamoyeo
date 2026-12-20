package badamoyeo_api.auth.dto;

public record SignupRequest(
	String email,
	String password,
	String nickname,
	/** 이메일로 받은 6자리 인증번호. */
	String verificationCode
) {
}
