package com.danielagapov.spawn.analytics.api.dto;

import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.shared.util.FeedbackType;

import java.io.Serializable;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One of the signed-in user's own feedback submissions, as shown in the apps' "Your feedback" list.
 * Unlike {@link FetchFeedbackSubmissionDTO} (admin view) it carries no email/user fields, and the
 * resolution note is sanitized for end users.
 */
public record MyFeedbackDTO(
        UUID id,
        FeedbackType type,
        String message,
        FeedbackStatus status,
        String resolutionComment,
        String imageUrl,
        OffsetDateTime submittedAt,
        OffsetDateTime resolvedAt
) implements Serializable {
}
