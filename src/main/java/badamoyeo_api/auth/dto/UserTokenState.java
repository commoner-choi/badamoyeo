package badamoyeo_api.auth.dto;

public record UserTokenState(
	String status,
	String role,
	int tokenVersion
) {
}
