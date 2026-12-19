package com.danielagapov.spawn.analytics.internal.services;

import com.danielagapov.spawn.analytics.api.dto.CreateFeedbackSubmissionDTO;
import com.danielagapov.spawn.analytics.api.dto.FetchFeedbackSubmissionDTO;
import com.danielagapov.spawn.analytics.api.dto.MyFeedbackDTO;
import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.analytics.internal.domain.FeedbackSubmission;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

public interface IFeedbackSubmissionService {
    /**
     * Submits user feedback with or without an image attachment
     * 
     * @param dto The feedback data transfer object
     * @return The created feedback submission entity
     * @throws IOException If there is an error processing the image
     */
    FetchFeedbackSubmissionDTO submitFeedback(CreateFeedbackSubmissionDTO dto) throws IOException;
    
    /**
     * Marks a feedback submission as resolved with an optional resolution comment
     * 
     * @param id The ID of the feedback submission to resolve
     * @param resolutionComment An optional comment to add when resolving the feedback
     * @return The updated feedback submission DTO
     */
    FetchFeedbackSubmissionDTO resolveFeedback(UUID id, String resolutionComment);
    
    /**
     * Marks a feedback submission as in progress with an optional comment
     * 
     * @param id The ID of the feedback submission to mark as in progress
     * @param comment An optional comment to add
     * @return The updated feedback submission DTO
     */
    FetchFeedbackSubmissionDTO markFeedbackInProgress(UUID id, String comment);
    
    /**
     * Updates a feedback submission status with an optional comment
     * 
     * @param id The ID of the feedback submission to update
     * @param status The new status for the feedback
     * @param comment An optional comment to add
     * @return The updated feedback submission DTO
     */
    FetchFeedbackSubmissionDTO updateFeedbackStatus(UUID id, FeedbackStatus status, String comment);
    
    /**
     * Archives a feedback submission (admin-only hiding; status and the submitter's view are untouched). Idempotent.
     */
    FetchFeedbackSubmissionDTO archiveFeedback(UUID id);

    /**
     * Unarchives a feedback submission. Idempotent.
     */
    FetchFeedbackSubmissionDTO unarchiveFeedback(UUID id);

    /**
     * Retrieves all feedback submissions
     * 
     * @return A list of all feedback submission DTOs
     */
    List<FetchFeedbackSubmissionDTO> getAllFeedbacks();
    
    /**
     * The given user's own feedback submissions, newest first, with resolution notes made safe for end users
     *
     * @param userId The signed-in user
     * @return The user's submissions
     */
    List<MyFeedbackDTO> getFeedbackForUser(UUID userId);

    /**
     * Deletes a feedback submission
     * 
     * @param id The ID of the feedback submission to delete
     */
    void deleteFeedback(UUID id);
}
