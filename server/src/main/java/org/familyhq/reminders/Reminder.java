package org.familyhq.reminders;

import java.time.Instant;
import java.util.UUID;

/**
 * @param addedBy the name of the person who added it
 * @param isForSubscription whether it was planned for a subscription, rather than typed
 * @param repeatEvery with repeatUnit, how often it repeats. All three are null if it does not
 * @param nextAt when the round after the current one is
 */
record Reminder(UUID id, String title, Instant dueAt, boolean isPrivate, String addedBy, boolean isForSubscription,
		Integer repeatEvery, Repeat.Unit repeatUnit, Instant nextAt) {
}
