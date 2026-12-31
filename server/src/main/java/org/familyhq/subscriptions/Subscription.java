package org.familyhq.subscriptions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.annotation.Id;

/** Something a person pays for regularly. */
class Subscription {

	/** Before a country code, as in .co.uk, these do not belong to one company. */
	private static final Set<String> SHARED_ENDINGS = Set.of("co", "com", "org", "net", "gov", "ac", "edu");

	@Id
	private final UUID id;

	private final UUID ownerId;

	/** The only person who can see it, or null when shared. */
	private UUID privateTo;

	private final String name;

	private BigDecimal cost;

	private String currency;

	private Frequency frequency;

	private LocalDate renewalDate;

	private boolean renewalEstimated;

	private boolean active;

	private String sender;

	private Instant lastEmailAt;

	private final Instant foundAt;

	private Instant confirmedAt;

	private Instant removedAt;

	private UUID removedBy;

	private int version;

	Subscription(UUID id, UUID ownerId, String name, boolean active, String sender, Instant lastEmailAt,
			Instant foundAt, int version) {
		this.id = id;
		this.ownerId = ownerId;
		this.name = name;
		this.active = active;
		this.sender = sender;
		this.lastEmailAt = lastEmailAt;
		this.foundAt = foundAt;
		this.version = version;
	}

	/** Private until its owner shares it. */
	static Subscription found(UUID ownerId, Finding finding) {
		Subscription subscription = new Subscription(UUID.randomUUID(), ownerId, finding.name(), finding.active(),
				finding.sender(), finding.lastEmailAt(), Instant.now(), 1);
		subscription.privateTo = ownerId;
		subscription.fillGaps(finding);
		return subscription;
	}

	/**
	 * Adds what later emails, or earlier ones read later, said about it. Emails from another
	 * company can only add missing details. Otherwise, anyone could send an email that
	 * marks someone's subscription as cancelled.
	 */
	void learn(Finding finding) {
		BigDecimal oldCost = cost;
		String oldCurrency = currency;
		Frequency oldFrequency = frequency;
		LocalDate oldRenewal = renewalDate;
		boolean wasActive = active;

		boolean sameCompany = company(sender).equals(company(finding.sender()));
		if (sameCompany && !finding.lastEmailAt().isBefore(lastEmailAt)) {
			replaceWith(finding);
		}
		fillGaps(finding);

		boolean detailsChanged = !same(oldCost, cost) || !Objects.equals(oldCurrency, currency)
				|| oldFrequency != frequency || wasActive != active;
		if (detailsChanged) {
			// Whoever agreed with the old details has not seen these.
			confirmedAt = null;
		}
		if (detailsChanged || !Objects.equals(oldRenewal, renewalDate)) {
			version++;
		}
	}

	private void replaceWith(Finding finding) {
		active = finding.active();
		sender = finding.sender();
		lastEmailAt = finding.lastEmailAt();
		if (finding.cost() != null) {
			cost = finding.cost();
			currency = finding.currency();
		}
		if (finding.frequency() != null) {
			frequency = finding.frequency();
		}
		if (finding.renewalDate() != null) {
			renewalDate = finding.renewalDate();
			renewalEstimated = finding.renewalEstimated();
		}
	}

	private void fillGaps(Finding finding) {
		if (cost == null) {
			cost = finding.cost();
			currency = finding.currency();
		}
		if (frequency == null) {
			frequency = finding.frequency();
		}
		if (renewalDate == null) {
			renewalDate = finding.renewalDate();
			renewalEstimated = finding.renewalEstimated();
		}
	}

	/** The part of an address a company registers, such as streamly.com or streamly.co.uk. */
	private static String company(String address) {
		String[] parts = address.substring(address.indexOf('@') + 1).split("\\.");
		int last = parts.length - 1;
		boolean twoPartEnding = last >= 2 && parts[last].length() == 2 && SHARED_ENDINGS.contains(parts[last - 1]);
		int kept = Math.min(parts.length, twoPartEnding ? 3 : 2);
		return String.join(".", Arrays.asList(parts).subList(parts.length - kept, parts.length));
	}

	private static boolean same(BigDecimal a, BigDecimal b) {
		return a == null || b == null ? a == b : a.compareTo(b) == 0;
	}

	void confirm() {
		if (confirmedAt == null) {
			confirmedAt = Instant.now();
			version++;
		}
	}

	void remove(UUID memberId) {
		if (removedAt == null) {
			removedAt = Instant.now();
			removedBy = memberId;
			version++;
		}
	}

	void restore() {
		if (removedAt != null) {
			removedAt = null;
			removedBy = null;
			version++;
		}
	}

	/** There is no way back, because others may be using it by then. See decision 0005. */
	void share() {
		if (privateTo != null) {
			privateTo = null;
			version++;
		}
	}

	boolean isVisibleTo(UUID memberId) {
		return privateTo == null || privateTo.equals(memberId);
	}

	int version() {
		return version;
	}

}
