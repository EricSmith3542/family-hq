package org.familyhq.subscriptions;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.Valid;

import org.familyhq.ai.AiModel;
import org.familyhq.identity.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Lets each person choose when their own email is scanned. */
@RestController
@RequestMapping("/api/email-scan")
class EmailScanController {

	private final EmailScans scans;

	private final AiModel ai;

	EmailScanController(EmailScans scans, AiModel ai) {
		this.scans = scans;
		this.ai = ai;
	}

	/** @param lastResult means nothing until finishedAt is set */
	record Status(boolean aiSetUp, ScanSchedule schedule, Instant nextScanAt, boolean running, Instant finishedAt,
			EmailScans.Result lastResult) {
	}

	@GetMapping
	Status status(@AuthenticationPrincipal Jwt token) {
		EmailScans.State state = scans.state(memberId(token));
		return new Status(ai.isSetUp(), state.schedule(), state.nextScanAt(), state.running(), state.finishedAt(),
				state.lastResult());
	}

	@PostMapping("/schedule")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void setSchedule(@Valid @RequestBody ScanSchedule schedule, @AuthenticationPrincipal Jwt token) {
		scans.setSchedule(memberId(token), schedule);
	}

	@PostMapping("/start")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void start(@AuthenticationPrincipal Jwt token) {
		scans.scanSoon(memberId(token));
	}

	private static UUID memberId(Jwt token) {
		return SignedIn.from(token).memberId();
	}

}
