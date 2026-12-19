package com.danielagapov.spawn.analytics.internal.repositories;

import com.danielagapov.spawn.analytics.internal.domain.FeedbackSubmission;
import com.danielagapov.spawn.shared.util.FeedbackStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface IFeedbackSubmissionRepository extends JpaRepository<FeedbackSubmission, UUID> {
    List<FeedbackSubmission> findByFromUser_IdOrderBySubmittedAtDesc(UUID userId);

    /** Resolved feedback whose "resolved" push hasn't been handled yet, across all users. */
    List<FeedbackSubmission> findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus status);

    /** Same, for one user. */
    List<FeedbackSubmission> findByFromUser_IdAndStatusAndResolutionNotifiedAtIsNull(UUID userId, FeedbackStatus status);
}
