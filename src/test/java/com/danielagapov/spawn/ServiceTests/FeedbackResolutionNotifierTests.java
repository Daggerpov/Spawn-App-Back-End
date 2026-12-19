package com.danielagapov.spawn.ServiceTests;

import com.danielagapov.spawn.analytics.internal.domain.FeedbackSubmission;
import com.danielagapov.spawn.analytics.internal.repositories.IFeedbackSubmissionRepository;
import com.danielagapov.spawn.analytics.internal.services.FeedbackResolutionNotifier;
import com.danielagapov.spawn.notification.internal.services.NotificationService;
import com.danielagapov.spawn.shared.events.NotificationEvent;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.user.internal.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FeedbackResolutionNotifierTests {
    @Mock private IFeedbackSubmissionRepository repository;
    @Mock private NotificationService notificationService;
    @Mock private ILogger logger;

    private FeedbackResolutionNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new FeedbackResolutionNotifier(repository, notificationService, logger);
    }

    private User user() {
        User u = new User();
        u.setId(UUID.randomUUID());
        return u;
    }

    private FeedbackSubmission resolved(User user, String note, OffsetDateTime resolvedAt) {
        FeedbackSubmission f = new FeedbackSubmission();
        f.setId(UUID.randomUUID());
        f.setFromUser(user);
        f.setStatus(FeedbackStatus.RESOLVED);
        f.setResolutionComment(note);
        f.setSubmittedAt(resolvedAt.minusDays(2));
        f.setResolvedAt(resolvedAt);
        return f;
    }

    private NotificationEvent captureSentEvent(UUID userId) {
        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notificationService).sendToDevicesWithFeature(captor.capture(), eq(userId), eq("feedback_history"));
        return captor.getValue();
    }

    @Test
    void sweep_SendsOnePushPerUser_AndStampsAllTheirItems() {
        User a = user();
        User b = user();
        OffsetDateTime now = OffsetDateTime.now();
        FeedbackSubmission a1 = resolved(a, "Fixed in iOS 2.10 (https://github.com/x/y/pull/1)", now.minusHours(5));
        FeedbackSubmission a2 = resolved(a, "Added", now.minusHours(1));
        FeedbackSubmission b1 = resolved(b, "Fixed in iOS 2.10 (https://github.com/x/y/pull/1)", now);
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(a1, b1, a2));
        when(notificationService.sendToDevicesWithFeature(any(), any(), eq("feedback_history"))).thenReturn(true);

        notifier.sweep();

        verify(notificationService, times(2)).sendToDevicesWithFeature(any(), any(), any());
        NotificationEvent forA = captureForUser(a.getId());
        assertEquals("2 of your feedback reports were resolved", forA.getTitle());
        assertEquals("Tap to see what changed.", forA.getMessage());
        assertEquals("feedback_resolved", forA.getData().get("type"));
        assertEquals(a2.getId().toString(), forA.getData().get("feedbackId")); // newest resolved item

        NotificationEvent forB = captureForUser(b.getId());
        assertEquals("Your feedback was resolved", forB.getTitle());
        assertEquals("Fixed in iOS 2.10", forB.getMessage());
        assertEquals(b1.getId().toString(), forB.getData().get("feedbackId"));

        assertNotNull(a1.getResolutionNotifiedAt());
        assertNotNull(a2.getResolutionNotifiedAt());
        assertNotNull(b1.getResolutionNotifiedAt());
    }

    private NotificationEvent captureForUser(UUID userId) {
        ArgumentCaptor<NotificationEvent> captor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notificationService, atLeastOnce()).sendToDevicesWithFeature(captor.capture(), eq(userId), eq("feedback_history"));
        return captor.getValue();
    }

    @Test
    void sweep_LeavesItemsPending_WhenUserHasNoCapableDevice() {
        User a = user();
        FeedbackSubmission item = resolved(a, "Fixed", OffsetDateTime.now());
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(item));
        when(notificationService.sendToDevicesWithFeature(any(), eq(a.getId()), any())).thenReturn(false);

        notifier.sweep();

        assertNull(item.getResolutionNotifiedAt());
        verify(repository, never()).saveAll(any());
    }

    @Test
    void sweep_OneUsersWithoutDevice_DoesNotBlockOthers() {
        User noDevice = user();
        User capable = user();
        FeedbackSubmission pending = resolved(noDevice, "Fixed", OffsetDateTime.now());
        FeedbackSubmission sent = resolved(capable, "Fixed", OffsetDateTime.now());
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(pending, sent));
        when(notificationService.sendToDevicesWithFeature(any(), eq(noDevice.getId()), any())).thenReturn(false);
        when(notificationService.sendToDevicesWithFeature(any(), eq(capable.getId()), any())).thenReturn(true);

        notifier.sweep();

        assertNull(pending.getResolutionNotifiedAt());
        assertNotNull(sent.getResolutionNotifiedAt());
    }

    @Test
    void sweep_StampsTestEntriesWithoutPushing_EvenWithoutCapableDevice() {
        User a = user();
        FeedbackSubmission test = resolved(a, "Test entry, ignore", OffsetDateTime.now());
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(test));

        notifier.sweep();

        assertNotNull(test.getResolutionNotifiedAt());
        verify(notificationService, never()).sendToDevicesWithFeature(any(), any(), any());
    }

    @Test
    void sweep_TestEntryDoesNotCountTowardsTheGroupedPush() {
        User a = user();
        OffsetDateTime now = OffsetDateTime.now();
        FeedbackSubmission test = resolved(a, "test entry", now);
        FeedbackSubmission real = resolved(a, "Fixed it (https://github.com/x/y/pull/2)", now.minusHours(3));
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(test, real));
        when(notificationService.sendToDevicesWithFeature(any(), eq(a.getId()), any())).thenReturn(true);

        notifier.sweep();

        NotificationEvent event = captureSentEvent(a.getId());
        assertEquals("Your feedback was resolved", event.getTitle());
        assertEquals("Fixed it", event.getMessage());
        assertEquals(real.getId().toString(), event.getData().get("feedbackId"));
        assertNotNull(test.getResolutionNotifiedAt());
        assertNotNull(real.getResolutionNotifiedAt());
    }

    @Test
    void sweep_UsesDefaultBody_WhenNoteIsEmptyAfterSanitizing_AndTruncatesLongNotes() {
        User a = user();
        User b = user();
        FeedbackSubmission onlyLink = resolved(a, "(https://github.com/x/y/pull/3)", OffsetDateTime.now());
        FeedbackSubmission longNote = resolved(b, "word ".repeat(60).trim(), OffsetDateTime.now());
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(onlyLink, longNote));
        when(notificationService.sendToDevicesWithFeature(any(), any(), any())).thenReturn(true);

        notifier.sweep();

        assertEquals("Tap to see what changed.", captureForUser(a.getId()).getMessage());
        String body = captureForUser(b.getId()).getMessage();
        assertEquals(120, body.length());
        assertTrue(body.endsWith("\u2026"));
    }

    @Test
    void sweep_SkipsFeedbackWhoseSubmitterWasDeleted() {
        FeedbackSubmission orphan = resolved(null, "Fixed", OffsetDateTime.now());
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(orphan));

        notifier.sweep();

        verify(notificationService, never()).sendToDevicesWithFeature(any(), any(), any());
        assertNull(orphan.getResolutionNotifiedAt());
    }

    @Test
    void notifyUser_HandlesOnlyThatUsersPendingItems() {
        User a = user();
        FeedbackSubmission item = resolved(a, "Fixed", OffsetDateTime.now());
        when(repository.findByFromUser_IdAndStatusAndResolutionNotifiedAtIsNull(a.getId(), FeedbackStatus.RESOLVED)).thenReturn(List.of(item));
        when(notificationService.sendToDevicesWithFeature(any(), eq(a.getId()), any())).thenReturn(true);

        notifier.notifyUser(a.getId());

        assertNotNull(item.getResolutionNotifiedAt());
        verify(repository, never()).findByStatusAndResolutionNotifiedAtIsNull(any());
    }

    @Test
    void sweep_AFailingUserDoesNotStopTheSweep() {
        User bad = user();
        User good = user();
        FeedbackSubmission badItem = resolved(bad, "Fixed", OffsetDateTime.now());
        FeedbackSubmission goodItem = resolved(good, "Fixed", OffsetDateTime.now());
        when(repository.findByStatusAndResolutionNotifiedAtIsNull(FeedbackStatus.RESOLVED)).thenReturn(List.of(badItem, goodItem));
        when(notificationService.sendToDevicesWithFeature(any(), eq(bad.getId()), any())).thenThrow(new RuntimeException("fcm down"));
        when(notificationService.sendToDevicesWithFeature(any(), eq(good.getId()), any())).thenReturn(true);

        notifier.sweep();

        assertNull(badItem.getResolutionNotifiedAt());
        assertNotNull(goodItem.getResolutionNotifiedAt());
    }
}
