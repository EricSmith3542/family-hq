package org.familyhq.reminders;

import java.time.Instant;
import java.util.UUID;

/**
 * @param addedBy the name of the person who added it
 * @param isForSubscription whether it was planned for a subscription, rather than typed
 */
record Reminder(UUID id, String title, Instant dueAt, boolean isPrivate, String addedBy, boolean isForSubscription) {
}
