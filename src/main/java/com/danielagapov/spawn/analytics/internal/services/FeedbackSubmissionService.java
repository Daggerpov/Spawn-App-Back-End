package com.danielagapov.spawn.analytics.internal.services;

import com.danielagapov.spawn.analytics.api.dto.CreateFeedbackSubmissionDTO;
import com.danielagapov.spawn.auth.internal.services.IEmailService;
import com.danielagapov.spawn.analytics.api.dto.FetchFeedbackSubmissionDTO;
import com.danielagapov.spawn.analytics.api.dto.MyFeedbackDTO;
import com.danielagapov.spawn.shared.util.FeedbackResolutionNote;
import com.danielagapov.spawn.shared.util.EntityType;
import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException;
import com.danielagapov.spawn.shared.exceptions.Base.BaseSaveException;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.util.FeedbackSubmissionMapper;
import com.danielagapov.spawn.analytics.internal.domain.FeedbackSubmission;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.analytics.internal.repositories.IFeedbackSubmissionRepository;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import com.danielagapov.spawn.media.internal.services.IS3Service;
import com.danielagapov.spawn.shared.util.LoggingUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;
import io.github.cdimascio.dotenv.Dotenv;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class FeedbackSubmissionService implements IFeedbackSubmissionService {

    private final IFeedbackSubmissionRepository repository;
    private final ILogger logger;
    private final IUserRepository userRepository;
    private final IS3Service s3Service;
    private final IEmailService emailService;
    private final FeedbackResolutionNotifier resolutionNotifier;

    private static final String ADMIN_PORTAL_URL = "https://getspawn.com/admin";

    // Where new-feedback alerts go (comma-separated for several people); alerts are off when unset
    private static final List<String> FEEDBACK_NOTIFY_EMAILS =
            parseRecipients(Dotenv.configure().ignoreIfMissing().load().get("FEEDBACK_NOTIFY_EMAIL"));

    public static List<String> parseRecipients(String raw) {
        if (raw == null) return List.of();
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    @Autowired
    public FeedbackSubmissionService(IFeedbackSubmissionRepository repository,
                                     IUserRepository userRepository,
                                     ILogger logger,
                                     IS3Service s3Service,
                                     IEmailService emailService,
                                     FeedbackResolutionNotifier resolutionNotifier) {
        this.repository = repository;
        this.logger = logger;
        this.userRepository = userRepository;
        this.s3Service = s3Service;
        this.emailService = emailService;
        this.resolutionNotifier = resolutionNotifier;
    }

    @Override
    @Transactional
    public FetchFeedbackSubmissionDTO submitFeedback(CreateFeedbackSubmissionDTO dto) {
        try {
            // Find user
            UUID userId = dto.getFromUserId();
            User user = Optional.ofNullable(userId)
                    .flatMap(userRepository::findById)
                    .orElseThrow(() -> new BaseNotFoundException(EntityType.User, userId));

            logger.info("Submitting feedback from user: " + LoggingUtils.formatUserInfo(user));

            // Upload image to S3 if present
            String imageUrl = null;
            byte[] imageData = dto.getImageData();
            if (imageData != null && imageData.length > 0) {
                logger.info("Uploading feedback image for user: " + LoggingUtils.formatUserInfo(user));
                imageUrl = s3Service.putObjectWithKey(imageData, "feedback/" + UUID.randomUUID());
            }

            // Create entity from DTO
            FeedbackSubmission feedbackSubmission = FeedbackSubmissionMapper.toEntity(dto, user);

            // Set image URL if we uploaded an image
            if (imageUrl != null) {
                feedbackSubmission.setImageUrl(imageUrl);
            }

            // Save and return the entity
            FeedbackSubmission saved = repository.save(feedbackSubmission);
            logger.info("Feedback saved successfully from user: " + LoggingUtils.formatUserInfo(user) +
                    " with ID: " + saved.getId());
            notifyNewFeedback(saved, user);
            return FeedbackSubmissionMapper.toDTO(saved);
        } catch (DataAccessException e) {
            logger.error("Failed to save feedback submission from user " +
                    LoggingUtils.formatUserIdInfo(dto.getFromUserId()) + ": " + e.getMessage());
            throw new BaseSaveException("Failed to save feedback submission: " + e.getMessage());
        } catch (Exception e) {
            logger.error("Error submitting feedback from user " +
                    LoggingUtils.formatUserIdInfo(dto.getFromUserId()) + ": " + e.getMessage());
            throw e;
        }
    }

    /** Emails the team about a new submission. Async, so a failed send never blocks the user. */
    private void notifyNewFeedback(FeedbackSubmission feedback, User user) {
        if (FEEDBACK_NOTIFY_EMAILS.isEmpty()) return;
        try {
            String type = feedback.getType() != null ? feedback.getType().name() : "GENERAL_FEEDBACK";
            String message = feedback.getMessage() != null ? feedback.getMessage() : "";
            String htmlBody = buildNewFeedbackHtml(feedback, user);
            String preview = message.length() > 60 ? message.substring(0, 60) + "…" : message;
            String subject = "Spawn feedback (" + type + "): " + preview.replaceAll("\\s+", " ");
            for (String recipient : FEEDBACK_NOTIFY_EMAILS) {
                emailService.sendEmail(recipient, subject, htmlBody);
            }
        } catch (Exception e) {
            logger.error("Failed to queue new-feedback email: " + e.getMessage());
        }
    }

    /** The alert email's HTML: sender, message, inline screenshot, and a link to the admin portal. */
    public static String buildNewFeedbackHtml(FeedbackSubmission feedback, User user) {
        String type = feedback.getType() != null ? feedback.getType().name() : "GENERAL_FEEDBACK";
        String from = (user.getName() != null ? user.getName() : "") + " (@" + user.getUsername() + ")";
        String email = feedback.getFromUserEmail() != null ? feedback.getFromUserEmail() : user.getEmail();
        String message = feedback.getMessage() != null ? feedback.getMessage() : "";
        StringBuilder html = new StringBuilder()
                .append("<h2>New Spawn feedback: ").append(HtmlUtils.htmlEscape(type)).append("</h2>")
                .append("<p><b>From:</b> ").append(HtmlUtils.htmlEscape(from));
        if (email != null) html.append(" &lt;").append(HtmlUtils.htmlEscape(email)).append("&gt;");
        html.append("</p><p style=\"white-space:pre-wrap\">").append(HtmlUtils.htmlEscape(message)).append("</p>");
        if (feedback.getImageUrl() != null) {
            // Shown in the email itself (the CDN URL is public), linking to the full-size image.
            String src = HtmlUtils.htmlEscape(feedback.getImageUrl());
            html.append("<p><a href=\"").append(src).append("\"><img src=\"").append(src)
                    .append("\" alt=\"Attached screenshot\" width=\"320\" style=\"max-width:100%;height:auto;")
                    .append("border:1px solid #ddd;border-radius:8px\"></a></p>");
        }
        html.append("<p><a href=\"").append(ADMIN_PORTAL_URL).append("\">Open in admin portal</a></p>");
        html.append("<p style=\"color:#888\">Feedback ID ").append(feedback.getId()).append("</p>");
        return html.toString();
    }

    @Override
    @Transactional
    public FetchFeedbackSubmissionDTO resolveFeedback(UUID id, String resolutionComment) {
        try {
            FeedbackSubmission feedback = repository.findById(id)
                    .orElseThrow(() -> new BaseNotFoundException(EntityType.FeedbackSubmission, id));

            User submitter = feedback.getFromUser();
            logger.info("Resolving feedback with ID: " + id + " from user: " +
                    LoggingUtils.formatUserInfo(submitter));

            applyStatus(feedback, FeedbackStatus.RESOLVED);

            // Always set the resolution comment, even if it's empty
            // This ensures frontend knows a comment was provided but might be empty
            feedback.setResolutionComment(resolutionComment != null ? resolutionComment.trim() : "");

            FeedbackSubmission updated = repository.save(feedback);
            logger.info("Feedback with ID: " + id + " marked as resolved successfully");
            notifyResolvedAfterCommit(updated);
            return FeedbackSubmissionMapper.toDTO(updated);
        } catch (Exception e) {
            logger.error("Error resolving feedback with ID: " + id + ": " + e.getMessage());
            throw e;
        }
    }

    @Override
    @Transactional
    public FetchFeedbackSubmissionDTO markFeedbackInProgress(UUID id, String comment) {
        try {
            FeedbackSubmission feedback = repository.findById(id)
                    .orElseThrow(() -> new BaseNotFoundException(EntityType.FeedbackSubmission, id));

            User submitter = feedback.getFromUser();
            logger.info("Marking feedback with ID: " + id + " from user: " +
                    LoggingUtils.formatUserInfo(submitter) + " as in progress");

            applyStatus(feedback, FeedbackStatus.IN_PROGRESS);

            // Set comment if provided
            if (comment != null && !comment.trim().isEmpty()) {
                feedback.setResolutionComment(comment.trim());
            }

            FeedbackSubmission updated = repository.save(feedback);
            logger.info("Feedback with ID: " + id + " marked as in progress successfully");
            return FeedbackSubmissionMapper.toDTO(updated);
        } catch (Exception e) {
            logger.error("Error marking feedback with ID: " + id + " as in progress: " + e.getMessage());
            throw e;
        }
    }

    @Override
    @Transactional
    public FetchFeedbackSubmissionDTO updateFeedbackStatus(UUID id, FeedbackStatus status, String comment) {
        try {
            FeedbackSubmission feedback = repository.findById(id)
                    .orElseThrow(() -> new BaseNotFoundException(EntityType.FeedbackSubmission, id));

            User submitter = feedback.getFromUser();
            logger.info("Updating feedback with ID: " + id + " from user: " +
                    LoggingUtils.formatUserInfo(submitter) + " to status: " + status);

            applyStatus(feedback, status);

            // Set comment if provided
            if (comment != null && !comment.trim().isEmpty()) {
                feedback.setResolutionComment(comment.trim());
            }

            FeedbackSubmission updated = repository.save(feedback);
            logger.info("Feedback with ID: " + id + " status updated successfully to: " + status);
            notifyResolvedAfterCommit(updated);
            return FeedbackSubmissionMapper.toDTO(updated);
        } catch (Exception e) {
            logger.error("Error updating feedback status with ID: " + id + ": " + e.getMessage());
            throw e;
        }
    }

    /**
     * Sets the status and keeps resolved_at / resolution_notified_at consistent with it: entering RESOLVED
     * stamps resolved_at and queues the push; leaving RESOLVED (reopening) clears both so a later resolve
     * notifies again. Re-saving an already resolved item changes neither.
     */
    private void applyStatus(FeedbackSubmission feedback, FeedbackStatus status) {
        FeedbackStatus previous = feedback.getStatus();
        feedback.setStatus(status);
        if (status == FeedbackStatus.RESOLVED) {
            if (previous != FeedbackStatus.RESOLVED || feedback.getResolvedAt() == null) {
                feedback.setResolvedAt(OffsetDateTime.now());
            }
            if (previous != FeedbackStatus.RESOLVED) {
                feedback.setResolutionNotifiedAt(null);
            }
        } else {
            feedback.setResolvedAt(null);
            feedback.setResolutionNotifiedAt(null);
        }
    }

    /** Tries the "resolved" push for the submitter once the status change is committed (the sweep retries anyway). */
    private void notifyResolvedAfterCommit(FeedbackSubmission feedback) {
        if (feedback.getStatus() != FeedbackStatus.RESOLVED || feedback.getFromUser() == null || resolutionNotifier == null) {
            return;
        }
        UUID userId = feedback.getFromUser().getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    resolutionNotifier.notifyUser(userId);
                }
            });
        } else {
            resolutionNotifier.notifyUser(userId);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<MyFeedbackDTO> getFeedbackForUser(UUID userId) {
        return repository.findByFromUser_IdOrderBySubmittedAtDesc(userId).stream()
                .map(feedback -> new MyFeedbackDTO(
                        feedback.getId(),
                        feedback.getType(),
                        feedback.getMessage(),
                        feedback.getStatus(),
                        FeedbackResolutionNote.sanitize(feedback.getResolutionComment()),
                        feedback.getImageUrl(),
                        feedback.getSubmittedAt(),
                        feedback.getResolvedAt()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<FetchFeedbackSubmissionDTO> getAllFeedbacks() {
        try {
            logger.info("Retrieving all feedback submissions");
            List<FeedbackSubmission> feedbacks = repository.findAll();
            List<FetchFeedbackSubmissionDTO> feedbackDTOs = feedbacks.stream()
                    .map(FeedbackSubmissionMapper::toDTO)
                    .collect(Collectors.toList());
            logger.info("Retrieved " + feedbackDTOs.size() + " feedback submissions");
            return feedbackDTOs;
        } catch (DataAccessException e) {
            logger.error("Error fetching feedbacks from database: " + e.getMessage());
            throw new RuntimeException("Error fetching feedbacks from database", e);
        }
    }

    @Override
    @Transactional
    public FetchFeedbackSubmissionDTO archiveFeedback(UUID id) {
        FeedbackSubmission feedback = repository.findById(id)
                .orElseThrow(() -> new BaseNotFoundException(EntityType.FeedbackSubmission, id));
        if (feedback.getArchivedAt() == null) {
            feedback.setArchivedAt(java.time.OffsetDateTime.now());
            feedback = repository.save(feedback);
        }
        logger.info("Archived feedback with ID: " + id);
        return FeedbackSubmissionMapper.toDTO(feedback);
    }

    @Override
    @Transactional
    public FetchFeedbackSubmissionDTO unarchiveFeedback(UUID id) {
        FeedbackSubmission feedback = repository.findById(id)
                .orElseThrow(() -> new BaseNotFoundException(EntityType.FeedbackSubmission, id));
        if (feedback.getArchivedAt() != null) {
            feedback.setArchivedAt(null);
            feedback = repository.save(feedback);
        }
        logger.info("Unarchived feedback with ID: " + id);
        return FeedbackSubmissionMapper.toDTO(feedback);
    }

    @Override
    @Transactional
    public void deleteFeedback(UUID id) {
        try {
            FeedbackSubmission feedback = repository.findById(id).orElse(null);
            if (feedback != null) {
                User submitter = feedback.getFromUser();
                logger.info("Deleting feedback with ID: " + id + " from user: " +
                        LoggingUtils.formatUserInfo(submitter));
            } else {
                logger.info("Deleting feedback with ID: " + id + " (feedback details not available)");
            }

            repository.deleteById(id);
            logger.info("Feedback with ID: " + id + " deleted successfully");
        } catch (Exception e) {
            logger.error("Error deleting feedback with ID: " + id + ": " + e.getMessage());
            throw e;
        }
    }
}
