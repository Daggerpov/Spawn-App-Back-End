package com.danielagapov.spawn.ServiceTests;

import com.danielagapov.spawn.analytics.api.dto.CreateFeedbackSubmissionDTO;
import com.danielagapov.spawn.analytics.api.dto.FetchFeedbackSubmissionDTO;
import com.danielagapov.spawn.shared.util.FeedbackType;
import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.analytics.internal.domain.FeedbackSubmission;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.analytics.internal.repositories.IFeedbackSubmissionRepository;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import com.danielagapov.spawn.analytics.internal.services.FeedbackAlertEmail;
import com.danielagapov.spawn.analytics.internal.services.FeedbackSubmissionService;
import com.danielagapov.spawn.media.internal.services.IS3Service;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class FeedbackSubmissionServiceTests {

    @Mock
    private IFeedbackSubmissionRepository repository;

    @Mock
    private IUserRepository userRepository;

    @Mock
    private ILogger logger;
    
    @Mock
    private IS3Service s3Service;

    @Mock
    private com.danielagapov.spawn.analytics.internal.services.FeedbackResolutionNotifier resolutionNotifier;

    @InjectMocks
    private FeedbackSubmissionService service;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    public void submitFeedback_ShouldSaveFeedback_WhenValidInputProvided() throws IOException {
        // Arrange
        UUID userId = UUID.randomUUID();
        CreateFeedbackSubmissionDTO dto = new CreateFeedbackSubmissionDTO(
                FeedbackType.BUG,
                userId,
                "Test feedback message",
                null
        );

        User user = new User();
        user.setId(userId);
        user.setEmail("user@example.com");

        FeedbackSubmission feedbackSubmission = new FeedbackSubmission();
        feedbackSubmission.setId(UUID.randomUUID());
        feedbackSubmission.setType(FeedbackType.BUG);
        feedbackSubmission.setFromUser(user);
        feedbackSubmission.setFromUserEmail(user.getEmail());
        feedbackSubmission.setMessage("Test feedback message");
        
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(repository.save(any(FeedbackSubmission.class))).thenReturn(feedbackSubmission);

        // Act
        FetchFeedbackSubmissionDTO saved = service.submitFeedback(dto);

        // Assert
        assertNotNull(saved);
        assertEquals(dto.getType(), saved.getType());
        assertEquals(user.getEmail(), saved.getFromUserEmail());
        assertEquals(dto.getMessage(), saved.getMessage());
        verify(repository).save(any(FeedbackSubmission.class));
    }

    @Test
    public void submitFeedback_ShouldThrowException_WhenUserNotFound() {
        // Arrange
        UUID userId = UUID.randomUUID();
        CreateFeedbackSubmissionDTO dto = new CreateFeedbackSubmissionDTO(
                FeedbackType.BUG,
                userId,
                "Test feedback message",
                null
        );

        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(BaseNotFoundException.class, () -> service.submitFeedback(dto));
    }

    @Test
    public void submitFeedback_ShouldThrowException_WhenUserIdIsNull() {
        // Arrange
        CreateFeedbackSubmissionDTO dto = new CreateFeedbackSubmissionDTO(
                FeedbackType.BUG,
                null,
                "Test feedback message",
                null
        );

        // Act & Assert
        assertThrows(BaseNotFoundException.class, () -> service.submitFeedback(dto));
    }
    
    @Test
    public void submitFeedback_ShouldUploadImage_WhenImageProvided() throws IOException {
        // Arrange
        UUID userId = UUID.randomUUID();
        byte[] imageData = "test image data".getBytes();
        CreateFeedbackSubmissionDTO dto = new CreateFeedbackSubmissionDTO(
                FeedbackType.BUG,
                userId,
                "Test feedback message",
                imageData
        );

        User user = new User();
        user.setId(userId);
        user.setEmail("user@example.com");

        String imageUrl = "https://s3.example.com/images/feedback/123";
        
        FeedbackSubmission savedFeedback = new FeedbackSubmission();
        savedFeedback.setId(UUID.randomUUID());
        savedFeedback.setType(FeedbackType.BUG);
        savedFeedback.setFromUser(user);
        savedFeedback.setFromUserEmail("user@example.com");
        savedFeedback.setMessage("Test feedback message");
        savedFeedback.setImageUrl(imageUrl);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(s3Service.putObjectWithKey(eq(imageData), anyString())).thenReturn(imageUrl);
        when(repository.save(any(FeedbackSubmission.class))).thenReturn(savedFeedback);

        // Act
        FetchFeedbackSubmissionDTO result = service.submitFeedback(dto);

        // Assert
        assertNotNull(result);
        assertEquals(imageUrl, result.getImageUrl());
        verify(s3Service).putObjectWithKey(eq(imageData), anyString());
    }

    @Test
    public void resolveFeedback_ShouldSetResolvedStatusAndComment_WhenFeedbackExists() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        FeedbackSubmission feedback = new FeedbackSubmission();
        feedback.setId(feedbackId);
        feedback.setType(FeedbackType.BUG);
        feedback.setMessage("Test message");
        feedback.setFromUserEmail("test@example.com");
        feedback.setStatus(FeedbackStatus.PENDING);
        
        FeedbackSubmission updatedFeedback = new FeedbackSubmission();
        updatedFeedback.setId(feedbackId);
        updatedFeedback.setType(FeedbackType.BUG);
        updatedFeedback.setMessage("Test message");
        updatedFeedback.setFromUserEmail("test@example.com");
        updatedFeedback.setStatus(FeedbackStatus.RESOLVED);
        updatedFeedback.setResolutionComment("Resolved reason");

        when(repository.findById(feedbackId)).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenReturn(updatedFeedback);

        // Act
        FetchFeedbackSubmissionDTO result = service.resolveFeedback(feedbackId, "Resolved reason");

        // Assert
        assertEquals(FeedbackStatus.RESOLVED, result.getStatus());
        assertEquals("Resolved reason", result.getResolutionComment());
        verify(repository).save(feedback);
    }

    @Test
    public void resolveFeedback_ShouldThrowException_WhenFeedbackNotFound() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        when(repository.findById(feedbackId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(BaseNotFoundException.class, () -> service.resolveFeedback(feedbackId, "Reason"));
    }

    @Test
    public void getAllFeedbacks_ShouldReturnListOfDTOs_WhenFeedbacksExist() {
        // Arrange
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("user@example.com");
        
        FeedbackSubmission feedback = new FeedbackSubmission();
        feedback.setId(UUID.randomUUID());
        feedback.setType(FeedbackType.BUG);
        feedback.setFromUser(user);
        feedback.setMessage("Feedback message");
        feedback.setFromUserEmail("user@example.com");
        feedback.setStatus(FeedbackStatus.PENDING);
        feedback.setResolutionComment(null);

        when(repository.findAll()).thenReturn(List.of(feedback));

        // Act
        List<FetchFeedbackSubmissionDTO> dtos = service.getAllFeedbacks();

        // Assert
        assertEquals(1, dtos.size());
        assertEquals("Feedback message", dtos.get(0).getMessage());
        assertEquals("user@example.com", dtos.get(0).getFromUserEmail());
        assertEquals(FeedbackStatus.PENDING, dtos.get(0).getStatus());
    }

    @Test
    public void deleteFeedback_ShouldDeleteFeedback_WhenFeedbackExists() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        doNothing().when(repository).deleteById(feedbackId);

        // Act & Assert
        assertDoesNotThrow(() -> service.deleteFeedback(feedbackId));
        verify(repository, times(1)).deleteById(feedbackId);
    }

    @Test
    public void deleteFeedback_ShouldLogError_WhenDeletionFails() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        RuntimeException exception = new RuntimeException("Deletion failed");
        doThrow(exception).when(repository).deleteById(feedbackId);

        // Act & Assert
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> service.deleteFeedback(feedbackId));
        assertEquals(exception, thrown);
        verify(logger, times(1)).error(eq("Error deleting feedback with ID: " + feedbackId + ": Deletion failed"));
        verify(repository, times(1)).deleteById(feedbackId);
    }

    @Test
    public void markFeedbackInProgress_ShouldSetInProgressStatusAndComment_WhenFeedbackExists() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        FeedbackSubmission feedback = new FeedbackSubmission();
        feedback.setId(feedbackId);
        feedback.setType(FeedbackType.BUG);
        feedback.setMessage("Test message");
        feedback.setFromUserEmail("test@example.com");
        feedback.setStatus(FeedbackStatus.PENDING);
        
        FeedbackSubmission updatedFeedback = new FeedbackSubmission();
        updatedFeedback.setId(feedbackId);
        updatedFeedback.setType(FeedbackType.BUG);
        updatedFeedback.setMessage("Test message");
        updatedFeedback.setFromUserEmail("test@example.com");
        updatedFeedback.setStatus(FeedbackStatus.IN_PROGRESS);
        updatedFeedback.setResolutionComment("Working on it");

        when(repository.findById(feedbackId)).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenReturn(updatedFeedback);

        // Act
        FetchFeedbackSubmissionDTO result = service.markFeedbackInProgress(feedbackId, "Working on it");

        // Assert
        assertEquals(FeedbackStatus.IN_PROGRESS, result.getStatus());
        assertEquals("Working on it", result.getResolutionComment());
        verify(repository).save(feedback);
    }
    
    @Test
    public void updateFeedbackStatus_ShouldUpdateStatusAndComment_WhenFeedbackExists() {
        // Arrange
        UUID feedbackId = UUID.randomUUID();
        FeedbackSubmission feedback = new FeedbackSubmission();
        feedback.setId(feedbackId);
        feedback.setType(FeedbackType.BUG);
        feedback.setMessage("Test message");
        feedback.setFromUserEmail("test@example.com");
        feedback.setStatus(FeedbackStatus.PENDING);
        
        FeedbackSubmission updatedFeedback = new FeedbackSubmission();
        updatedFeedback.setId(feedbackId);
        updatedFeedback.setType(FeedbackType.BUG);
        updatedFeedback.setMessage("Test message");
        updatedFeedback.setFromUserEmail("test@example.com");
        updatedFeedback.setStatus(FeedbackStatus.IN_PROGRESS);
        updatedFeedback.setResolutionComment("Status update comment");

        when(repository.findById(feedbackId)).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenReturn(updatedFeedback);

        // Act
        FetchFeedbackSubmissionDTO result = service.updateFeedbackStatus(feedbackId, FeedbackStatus.IN_PROGRESS, "Status update comment");

        // Assert
        assertEquals(FeedbackStatus.IN_PROGRESS, result.getStatus());
        assertEquals("Status update comment", result.getResolutionComment());
        verify(repository).save(feedback);
    }

    @Test
    void parseRecipients_splitsCommaSeparatedAddresses() {
        assertEquals(List.of("a@example.com", "b@example.com"),
                FeedbackSubmissionService.parseRecipients(" a@example.com, ,b@example.com "));
        assertEquals(List.of("a@example.com"), FeedbackSubmissionService.parseRecipients("a@example.com"));
        assertTrue(FeedbackSubmissionService.parseRecipients(null).isEmpty());
        assertTrue(FeedbackSubmissionService.parseRecipients("  ").isEmpty());
    }

    private FeedbackSubmission storedFeedback(FeedbackStatus status, User user) {
        FeedbackSubmission f = new FeedbackSubmission();
        f.setId(UUID.randomUUID());
        f.setType(FeedbackType.BUG);
        f.setMessage("Message");
        f.setFromUser(user);
        f.setStatus(status);
        return f;
    }

    private User someUser() {
        User u = new User();
        u.setId(UUID.randomUUID());
        return u;
    }

    @Test
    public void resolveFeedback_ShouldStampResolvedAt_ClearNotifiedAt_AndTryThePush() {
        User user = someUser();
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.IN_PROGRESS, user);
        feedback.setResolutionNotifiedAt(java.time.OffsetDateTime.now().minusDays(1));
        when(repository.findById(feedback.getId())).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenAnswer(inv -> inv.getArgument(0));

        FetchFeedbackSubmissionDTO result = service.resolveFeedback(feedback.getId(), "Fixed");

        assertNotNull(result.getResolvedAt());
        assertNotNull(feedback.getResolvedAt());
        assertNull(feedback.getResolutionNotifiedAt());
        verify(resolutionNotifier).notifyUser(user.getId());
    }

    @Test
    public void resolveFeedback_ShouldKeepResolvedAt_WhenAlreadyResolved() {
        User user = someUser();
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.RESOLVED, user);
        java.time.OffsetDateTime before = java.time.OffsetDateTime.now().minusDays(3);
        java.time.OffsetDateTime notified = before.plusMinutes(5);
        feedback.setResolvedAt(before);
        feedback.setResolutionNotifiedAt(notified);
        when(repository.findById(feedback.getId())).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenAnswer(inv -> inv.getArgument(0));

        service.resolveFeedback(feedback.getId(), "Edited note");

        assertEquals(before, feedback.getResolvedAt());
        assertEquals(notified, feedback.getResolutionNotifiedAt());
    }

    @Test
    public void updateFeedbackStatus_ShouldSetResolvedAt_WhenStatusBecomesResolved() {
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.PENDING, someUser());
        when(repository.findById(feedback.getId())).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateFeedbackStatus(feedback.getId(), FeedbackStatus.RESOLVED, "Done");

        assertNotNull(feedback.getResolvedAt());
        assertNull(feedback.getResolutionNotifiedAt());
        verify(resolutionNotifier).notifyUser(feedback.getFromUser().getId());
    }

    @Test
    public void updateFeedbackStatus_ShouldClearResolvedAndNotifiedAt_WhenReopened() {
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.RESOLVED, someUser());
        feedback.setResolvedAt(java.time.OffsetDateTime.now());
        feedback.setResolutionNotifiedAt(java.time.OffsetDateTime.now());
        when(repository.findById(feedback.getId())).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateFeedbackStatus(feedback.getId(), FeedbackStatus.PENDING, null);

        assertNull(feedback.getResolvedAt());
        assertNull(feedback.getResolutionNotifiedAt());
        verifyNoInteractions(resolutionNotifier);
    }

    @Test
    public void archiveAndUnarchive_ToggleArchivedAtWithoutChangingStatus() {
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.PENDING, someUser());
        when(repository.findById(feedback.getId())).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenAnswer(inv -> inv.getArgument(0));

        FetchFeedbackSubmissionDTO archived = service.archiveFeedback(feedback.getId());
        assertNotNull(archived.getArchivedAt());
        assertEquals(FeedbackStatus.PENDING, archived.getStatus());

        FetchFeedbackSubmissionDTO unarchived = service.unarchiveFeedback(feedback.getId());
        assertNull(unarchived.getArchivedAt());
        assertEquals(FeedbackStatus.PENDING, unarchived.getStatus());
    }

    @Test
    public void archiveFeedback_ThrowsNotFound_WhenMissing() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());
        assertThrows(com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException.class, () -> service.archiveFeedback(id));
    }

    @Test
    public void markFeedbackInProgress_ShouldClearResolvedAndNotifiedAt() {
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.RESOLVED, someUser());
        feedback.setResolvedAt(java.time.OffsetDateTime.now());
        feedback.setResolutionNotifiedAt(java.time.OffsetDateTime.now());
        when(repository.findById(feedback.getId())).thenReturn(Optional.of(feedback));
        when(repository.save(any(FeedbackSubmission.class))).thenAnswer(inv -> inv.getArgument(0));

        service.markFeedbackInProgress(feedback.getId(), "Looking again");

        assertNull(feedback.getResolvedAt());
        assertNull(feedback.getResolutionNotifiedAt());
    }

    @Test
    public void getFeedbackForUser_ShouldReturnSanitizedOwnFeedback() {
        User user = someUser();
        FeedbackSubmission resolved = storedFeedback(FeedbackStatus.RESOLVED, user);
        resolved.setResolutionComment("Fixed in iOS 2.10 (https://github.com/Daggerpov/Spawn-App-iOS-SwiftUI/pull/123)");
        resolved.setResolvedAt(java.time.OffsetDateTime.now());
        resolved.setImageUrl("https://cdn.example.com/feedback/1");
        resolved.setFromUserEmail("secret@example.com");
        FeedbackSubmission pending = storedFeedback(FeedbackStatus.PENDING, user);
        when(repository.findByFromUser_IdOrderBySubmittedAtDesc(user.getId())).thenReturn(List.of(pending, resolved));

        List<com.danielagapov.spawn.analytics.api.dto.MyFeedbackDTO> result = service.getFeedbackForUser(user.getId());

        assertEquals(2, result.size());
        assertEquals(pending.getId(), result.get(0).id());
        assertNull(result.get(0).resolutionComment());
        assertEquals("Fixed in iOS 2.10", result.get(1).resolutionComment());
        assertEquals("https://cdn.example.com/feedback/1", result.get(1).imageUrl());
        assertEquals(resolved.getResolvedAt(), result.get(1).resolvedAt());
        assertEquals(FeedbackStatus.RESOLVED, result.get(1).status());
    }

    @Test
    void newFeedbackEmail_ShouldLinkToAdminPortal_AndKeepInlineScreenshot() {
        User user = someUser();
        user.setName("Sam");
        user.setUsername("sam");
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.PENDING, user);
        feedback.setImageUrl("https://cdn.example.com/feedback/abc");

        String html = FeedbackSubmissionService.buildNewFeedbackHtml(feedback, user);

        assertTrue(html.contains("<a href=\"https://getspawn.com/admin\""));
        assertTrue(html.contains("Open admin portal"));
        assertTrue(html.contains("<img src=\"https://cdn.example.com/feedback/abc\""));
        assertTrue(html.contains(feedback.getId().toString()));
    }

    @Test
    void newFeedbackEmail_ShouldLinkToAdminPortal_WithoutScreenshot() {
        User user = someUser();
        user.setUsername("sam");
        String html = FeedbackSubmissionService.buildNewFeedbackHtml(storedFeedback(FeedbackStatus.PENDING, user), user);

        assertTrue(html.contains("https://getspawn.com/admin"));
        assertFalse(html.contains("<img"));
    }

    @Test
    void newFeedbackEmail_ShouldEscapeUserText_AndBuildSubject() {
        User user = someUser();
        user.setName("Sam <b>");
        user.setUsername("sam");
        FeedbackSubmission feedback = storedFeedback(FeedbackStatus.PENDING, user);
        feedback.setMessage("Line one <script>alert(1)</script>\nLine two");
        feedback.setImageUrl("http://insecure.example.com/x.png");

        String html = FeedbackSubmissionService.buildNewFeedbackHtml(feedback, user);

        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("Sam &lt;b&gt;"));
        assertFalse(html.contains("<img"), "non-https images are not embedded");
        assertEquals("Spawn · Bug: Line one <script>alert(1)</script> Line two",
                FeedbackAlertEmail.subject("BUG", feedback.getMessage()));
        assertEquals("Spawn · Feature request: " + "a".repeat(60) + "…",
                FeedbackAlertEmail.subject("FEATURE_REQUEST", "a".repeat(80)));
    }
}
