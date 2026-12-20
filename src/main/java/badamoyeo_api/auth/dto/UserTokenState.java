package badamoyeo_api.auth.dto;

public record UserTokenState(
	String status,
	int tokenVersion
) {
}
