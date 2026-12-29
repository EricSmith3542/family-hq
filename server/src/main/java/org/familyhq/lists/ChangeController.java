package org.familyhq.lists;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where devices send the changes people made, once they have a connection. */
@RestController
class ChangeController {

	private final ChangeService service;

	ChangeController(ChangeService service) {
		this.service = service;
	}

	record Request(@NotNull UUID deviceId, @NotNull @Size(max = 1000) List<@NotNull @Valid Change> changes) {
	}

	@PostMapping("/api/changes")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void save(@Valid @RequestBody Request request, @AuthenticationPrincipal Jwt token) {
		// Who made the change comes only from the token, never from the request.
		service.save(request.changes(), new Editor(UUID.fromString(token.getSubject()), request.deviceId()));
	}

}
