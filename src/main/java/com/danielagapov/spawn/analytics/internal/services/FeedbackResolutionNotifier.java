package com.danielagapov.spawn.analytics.internal.services;

import com.danielagapov.spawn.analytics.internal.domain.FeedbackSubmission;
import com.danielagapov.spawn.analytics.internal.repositories.IFeedbackSubmissionRepository;
import com.danielagapov.spawn.notification.internal.domain.DeviceToken;
import com.danielagapov.spawn.notification.internal.services.NotificationService;
import com.danielagapov.spawn.shared.events.FeedbackResolvedNotificationEvent;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.util.FeedbackResolutionNote;
import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.shared.util.LoggingUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sends the "your feedback was resolved" push, one per person, but only to devices whose app build has the
 * feedback list ({@code feedback_history}). Resolved feedback of people without such a device stays pending
 * (resolution_notified_at is null) until they update, so nobody gets a push that opens nothing.
 *
 * Runs right after a resolve through the API, and every few minutes as a sweep so feedback resolved any other
 * way (the admin portal, a raw SQL update) is also notified.
 */
@Service
public class FeedbackResolutionNotifier {
    static final String SINGLE_TITLE = "Your feedback was resolved";
    static final String DEFAULT_BODY = "Tap to see what changed.";

    private final IFeedbackSubmissionRepository repository;
    private final NotificationService notificationService;
    private final ILogger logger;

    @Autowired
    public FeedbackResolutionNotifier(IFeedbackSubmissionRepository repository,
                                      NotificationService notificationService,
                                      ILogger logger) {
        this.repository = repository;
        this.notificationService = notificationService;
        this.logger = logger;
    }

    /**
     * Every 5 minutes (first run a minute after startup). Deliberately not one big transaction: each user's
     * stamps are saved on their own, so one failure can't roll back the others and cause repeat pushes.
     */
    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public synchronized void sweep() {
        try {
            Map<UUID, List<FeedbackSubmission>> byUser = new LinkedHashMap<>();
            for (FeedbackSubmission feedback : repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)) {
                if (feedback.getFromUser() == null) continue; // submitter deleted their account
                byUser.computeIfAbsent(feedback.getFromUser().getId(), id -> new ArrayList<>()).add(feedback);
            }
            for (Map.Entry<UUID, List<FeedbackSubmission>> entry : byUser.entrySet()) {
                try {
                    notifyUserOf(entry.getKey(), entry.getValue());
                } catch (Exception e) {
                    logger.error("Feedback resolved push failed for user " + LoggingUtils.formatUserIdInfo(entry.getKey()) + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            logger.error("Feedback resolved sweep failed: " + e.getMessage());
        }
    }

    /** Immediate attempt for one user, right after one of their feedback items was resolved. */
    public synchronized void notifyUser(UUID userId) {
        try {
            notifyUserOf(userId, repository.findByFromUser_IdAndStatusAndResolutionNotifiedAtIsNull(userId, FeedbackStatus.RESOLVED));
        } catch (Exception e) {
            logger.error("Feedback resolved push failed for user " + LoggingUtils.formatUserIdInfo(userId) + ": " + e.getMessage());
        }
    }

    /** Package-private for tests: handles one user's resolved-but-unnotified items. */
    void notifyUserOf(UUID userId, List<FeedbackSubmission> pending) {
        if (pending == null || pending.isEmpty()) return;
        OffsetDateTime now = OffsetDateTime.now();

        List<FeedbackSubmission> toNotify = new ArrayList<>();
        List<FeedbackSubmission> skipped = new ArrayList<>();
        for (FeedbackSubmission feedback : pending) {
            if (FeedbackResolutionNote.isTestEntry(feedback.getResolutionComment())) {
                skipped.add(feedback);
            } else {
                toNotify.add(feedback);
            }
        }
        // Test entries are never pushed, regardless of devices
        stamp(skipped, now);

        if (toNotify.isEmpty()) return;

        FeedbackSubmission newest = toNotify.stream()
                .max(Comparator.comparing(FeedbackResolutionNotifier::resolvedOrSubmittedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElseThrow();
        String title;
        String body;
        if (toNotify.size() == 1) {
            title = SINGLE_TITLE;
            String note = FeedbackResolutionNote.truncate(
                    FeedbackResolutionNote.sanitize(newest.getResolutionComment()),
                    FeedbackResolutionNote.PUSH_BODY_MAX_LENGTH);
            body = note != null ? note : DEFAULT_BODY;
        } else {
            title = toNotify.size() + " of your feedback reports were resolved";
            body = DEFAULT_BODY;
        }

        boolean sent = notificationService.sendToDevicesWithFeature(
                new FeedbackResolvedNotificationEvent(userId, newest.getId(), title, body),
                userId, DeviceToken.FEATURE_FEEDBACK_HISTORY);
        if (!sent) {
            logger.info("No device with the feedback list for user " + LoggingUtils.formatUserIdInfo(userId)
                    + "; " + toNotify.size() + " resolved item(s) stay pending");
            return;
        }
        stamp(toNotify, now);
    }

    private void stamp(List<FeedbackSubmission> items, OffsetDateTime when) {
        if (items.isEmpty()) return;
        items.forEach(item -> item.setResolutionNotifiedAt(when));
        repository.saveAll(items);
    }

    private static OffsetDateTime resolvedOrSubmittedAt(FeedbackSubmission feedback) {
        return feedback.getResolvedAt() != null ? feedback.getResolvedAt() : feedback.getSubmittedAt();
    }
}
