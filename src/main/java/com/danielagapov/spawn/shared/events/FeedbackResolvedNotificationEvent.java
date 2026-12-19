package com.danielagapov.spawn.shared.events;

import com.danielagapov.spawn.shared.util.NotificationType;

import java.util.UUID;

/**
 * Tells a user that feedback they submitted was resolved. Push type string is "feedback_resolved";
 * the data carries the newest resolved item's id as {@code feedbackId}. Tapping it opens the feedback list.
 */
public class FeedbackResolvedNotificationEvent extends NotificationEvent {
    private final UUID userId;

    public FeedbackResolvedNotificationEvent(UUID userId, UUID newestFeedbackId, String title, String message) {
        super(NotificationType.FEEDBACK_RESOLVED);
        this.userId = userId;
        addData("feedbackId", newestFeedbackId.toString());
        setTitle(title);
        setMessage(message);
        findTargetUsers();
    }

    @Override
    public void findTargetUsers() {
        addTargetUser(userId);
    }
}
