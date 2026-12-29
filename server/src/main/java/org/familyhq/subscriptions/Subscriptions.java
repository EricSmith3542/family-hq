package org.familyhq.subscriptions;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.familyhq.email.Email;
import org.springframework.data.jdbc.core.JdbcAggregateTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Saves what was found in people's email, and what people decide about it. */
@Service
class Subscriptions {

	private final SubscriptionRepository repository;

	private final JdbcAggregateTemplate template;

	private final JdbcClient jdbc;

	Subscriptions(SubscriptionRepository repository, JdbcAggregateTemplate template, JdbcClient jdbc) {
		this.repository = repository;
		this.template = template;
		this.jdbc = jdbc;
	}

	List<String> names(UUID ownerId) {
		return repository.findNames(ownerId);
	}

	/**
	 * Saves what the emails said, and that they have been read, or neither.
	 *
	 * @return how many subscriptions were not known before
	 */
	@Transactional
	public int save(UUID ownerId, List<Email> emails, List<Finding> findings) {
		int added = 0;
		for (Finding finding : findings) {
			Subscription known = repository.findByName(ownerId, finding.name()).orElse(null);
			if (known == null) {
				template.insert(Subscription.found(ownerId, finding));
				added++;
			}
			else {
				known.learn(finding);
				template.update(known);
			}
		}
		for (Email email : emails) {
			markRead(ownerId, email.id());
		}
		return added;
	}

	void markRead(UUID ownerId, String emailId) {
		jdbc.sql("INSERT INTO scanned_email (member_id, email_id) VALUES (?, ?) ON CONFLICT DO NOTHING")
				.params(ownerId, emailId)
				.update();
	}

	@Transactional
	public void confirm(UUID id, int seenVersion, UUID memberId) {
		change(id, seenVersion, memberId, Subscription::confirm);
	}

	@Transactional
	public void remove(UUID id, int seenVersion, UUID memberId) {
		change(id, seenVersion, memberId, subscription -> subscription.remove(memberId));
	}

	@Transactional
	public void restore(UUID id, int seenVersion, UUID memberId) {
		change(id, seenVersion, memberId, Subscription::restore);
	}

	@Transactional
	public void share(UUID id, int seenVersion, UUID memberId, boolean shared) {
		change(id, seenVersion, memberId, subscription -> {
			if (!subscription.isOwnedBy(memberId)) {
				throw new ResponseStatusException(HttpStatus.FORBIDDEN);
			}
			subscription.share(shared);
		});
	}

	/**
	 * Decision 0004: nobody removes something without seeing what changed. If it is newer
	 * than what the person saw, nothing happens, and they can look and choose again.
	 */
	private void change(UUID id, int seenVersion, UUID memberId, Consumer<Subscription> action) {
		// Someone else's private one looks the same as one that does not exist.
		Subscription subscription = repository.findById(id)
				.filter(found -> found.isVisibleTo(memberId))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		if (subscription.version() != seenVersion) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
		action.accept(subscription);
		template.update(subscription);
	}

}
