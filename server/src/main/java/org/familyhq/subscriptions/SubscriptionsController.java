package org.familyhq.subscriptions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import org.familyhq.identity.SignedIn;
import org.springframework.beans.factory.annotation.Value;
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

@RestController
@RequestMapping("/api/subscriptions")
class SubscriptionsController {

	private final Subscriptions subscriptions;

	private final Currency currency;

	SubscriptionsController(Subscriptions subscriptions,
			@Value("${family-hq.subscriptions.currency}") Currency currency) {
		this.subscriptions = subscriptions;
		this.currency = currency;
	}

	record Overview(Currency currency, List<Listed> subscriptions) {
	}

	/** @param renewalDate the one that was entered. The next renewal is counted from it */
	record Listed(UUID id, String name, BigDecimal cost, Frequency frequency, LocalDate renewalDate,
			LocalDate nextRenewal, Integer remindDaysBefore, boolean isPrivate, String addedBy, int version) {

		private static Listed of(Subscription one, Instant now) {
			return new Listed(one.id(), one.name(), one.cost(), one.frequency(), one.renewalDate(),
					one.nextRenewal(now), one.remindDaysBefore(), one.isPrivate(), one.addedByName(), one.version());
		}

	}

	/**
	 * What a person fills in.
	 *
	 * @param remindDaysBefore null for no reminder
	 * @param isPrivate never assumed when missing, so that nothing is shared by mistake
	 * @param timeZone the person's own
	 */
	record Details(@NotBlank @Size(max = 100) @Pattern(regexp = "[^\\x00]*") String name,
			@NotNull @PositiveOrZero @DecimalMax(MAX_COST) @Digits(integer = 8, fraction = 2) BigDecimal cost,
			@NotNull Frequency frequency, @NotNull LocalDate renewalDate,
			@PositiveOrZero @Max(365) Integer remindDaysBefore, @NotNull Boolean isPrivate, @NotNull ZoneId timeZone) {

		/** Digits alone lets through a cost with an enormous exponent, such as 1E2147483647. */
		private static final String MAX_COST = "99999999.99";

		/** Catches typing mistakes, such as the year 20. */
		@AssertTrue
		boolean isRenewalDateLikely() {
			return renewalDate == null || (renewalDate.getYear() >= 2000 && renewalDate.getYear() <= 2100);
		}

	}

	record NewSubscription(@NotNull UUID id, @NotNull @Valid Details details) {
	}

	/** @param version the one the person was looking at */
	record Edit(@NotNull Integer version, @NotNull @Valid Details details) {
	}

	record Cancellation(@NotNull Integer version) {
	}

	/** Soonest renewal first. */
	@GetMapping
	Overview overview(@AuthenticationPrincipal Jwt token) {
		Instant now = Instant.now();
		return new Overview(currency, subscriptions.notCancelled(memberId(token)).stream()
				.map(subscription -> Listed.of(subscription, now))
				.sorted(Comparator.comparing(Listed::nextRenewal)
						.thenComparing(Listed::name, String.CASE_INSENSITIVE_ORDER))
				.toList());
	}

	@PostMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void add(@Valid @RequestBody NewSubscription request, @AuthenticationPrincipal Jwt token) {
		subscriptions.add(memberId(token), request.id(), request.details());
	}

	@PostMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void edit(@PathVariable UUID id, @Valid @RequestBody Edit request, @AuthenticationPrincipal Jwt token) {
		subscriptions.edit(memberId(token), id, request.version(), request.details());
	}

	@PostMapping("/{id}/cancel")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void cancel(@PathVariable UUID id, @Valid @RequestBody Cancellation request, @AuthenticationPrincipal Jwt token) {
		subscriptions.cancel(memberId(token), id, request.version());
	}

	private static UUID memberId(Jwt token) {
		return SignedIn.from(token).memberId();
	}

}
