package org.familyhq.notifications;

/**
 * What appears on someone's device.
 *
 * @param tag a newer notification with the same tag replaces the older one, so sending
 * one twice does not show it twice
 * @param url the page inside the app that tapping it opens
 */
public record Notification(String title, String body, String tag, String url) {
}
