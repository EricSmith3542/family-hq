package org.familyhq.reminders;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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

	/**
	 * Has either inSeconds or repeat. A one-off reminder is given in seconds from now, so a
	 * device with a wrong clock still gets it at the right time.
	 */
	record NewReminder(@NotNull UUID id, @NotBlank @Size(max = 200) @Pattern(regexp = "[^\\x00]*") String title,
			@Min(1) @Max(MINUTES_IN_A_YEAR * 60) Integer inSeconds, @Valid NewRepeat repeat, boolean isPrivate) {
	}

	/**
	 * @param startsAt the first round, on the clock in timeZone
	 * @param timeZone the person's own
	 */
	record NewRepeat(@NotNull @Min(1) @Max(999) Integer every, @NotNull Repeat.Unit unit,
			@NotNull LocalDateTime startsAt, @NotNull ZoneId timeZone) {
	}

	/** For a repeating reminder, the nextAt that the person was looking at. */
	record Done(Instant seenNextAt) {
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
		if ((request.inSeconds() == null) == (request.repeat() == null)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		String title = request.title().strip();
		if (request.repeat() == null) {
			Instant dueAt = Instant.now().plus(Duration.ofSeconds(request.inSeconds()));
			reminders.add(memberId(token), request.id(), title, dueAt, request.isPrivate());
		}
		else {
			reminders.addRepeating(memberId(token), request.id(), title, repeatOf(request.repeat()),
					request.isPrivate());
		}
	}

	private static Repeat repeatOf(NewRepeat request) {
		// To the second, which the database keeps exactly.
		LocalDateTime startsAt = request.startsAt().truncatedTo(ChronoUnit.SECONDS);
		LocalDateTime now = LocalDateTime.now(request.timeZone());
		if (startsAt.isBefore(now.minusYears(1)) || startsAt.isAfter(now.plusYears(1))) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		return new Repeat(request.every(), request.unit(), startsAt, request.timeZone());
	}

	@PostMapping("/{id}/snooze")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void snooze(@PathVariable UUID id, @Valid @RequestBody Snooze request, @AuthenticationPrincipal Jwt token) {
		requireFound(reminders.snooze(memberId(token), id, Duration.ofMinutes(request.minutes())));
	}

	@PostMapping("/{id}/done")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void done(@PathVariable UUID id, @RequestBody(required = false) Done request,
			@AuthenticationPrincipal Jwt token) {
		Instant seenNextAt = request == null ? null : request.seenNextAt();
		requireFound(reminders.markDone(memberId(token), id, seenNextAt));
	}

	/** Ends a repeating reminder for good. */
	@PostMapping("/{id}/stop")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void stop(@PathVariable UUID id, @AuthenticationPrincipal Jwt token) {
		requireFound(reminders.stop(memberId(token), id));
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
