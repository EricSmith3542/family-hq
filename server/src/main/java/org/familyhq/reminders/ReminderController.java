package org.familyhq.reminders;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.familyhq.identity.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/reminders")
class ReminderController {

	private static final int MINUTES_IN_A_YEAR = 366 * 24 * 60;

	private final Reminders reminders;

	ReminderController(Reminders reminders) {
		this.reminders = reminders;
	}

	/** Seconds from now, so a device with a wrong clock still gets it at the right time. */
	record NewReminder(@NotNull UUID id, @NotBlank @Size(max = 200) @Pattern(regexp = "[^\\x00]*") String title,
			@Min(1) @Max(MINUTES_IN_A_YEAR * 60) int inSeconds, boolean isPrivate) {
	}

	record Snooze(@Min(1) @Max(MINUTES_IN_A_YEAR) int minutes) {
	}

	@GetMapping
	List<Reminder> notDone(@AuthenticationPrincipal Jwt token) {
		return reminders.notDone(memberId(token));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void add(@Valid @RequestBody NewReminder request, @AuthenticationPrincipal Jwt token) {
		Instant dueAt = Instant.now().plus(Duration.ofSeconds(request.inSeconds()));
		reminders.add(memberId(token), request.id(), request.title().strip(), dueAt, request.isPrivate());
	}

	@PostMapping("/{id}/snooze")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void snooze(@PathVariable UUID id, @Valid @RequestBody Snooze request, @AuthenticationPrincipal Jwt token) {
		requireFound(reminders.snooze(memberId(token), id, Duration.ofMinutes(request.minutes())));
	}

	@PostMapping("/{id}/done")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void done(@PathVariable UUID id, @AuthenticationPrincipal Jwt token) {
		requireFound(reminders.markDone(memberId(token), id));
	}

	/** Someone else's private reminder looks the same as one that does not exist. */
	private static void requireFound(boolean found) {
		if (!found) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
	}

	private static UUID memberId(Jwt token) {
		return SignedIn.from(token).memberId();
	}

}
