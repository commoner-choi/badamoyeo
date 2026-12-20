package badamoyeo_api.auth.dto;

public record PasswordResetRequest(
	String email,
	String verificationCode,
	String newPassword,
	String newPasswordConfirm
) {
}
