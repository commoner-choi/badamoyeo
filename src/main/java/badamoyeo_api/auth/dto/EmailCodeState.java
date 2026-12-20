package badamoyeo_api.auth.dto;

public record EmailCodeState(
	int attempts,
	boolean used
) {
}
