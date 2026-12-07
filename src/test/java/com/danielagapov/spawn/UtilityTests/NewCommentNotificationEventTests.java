package com.danielagapov.spawn.UtilityTests;

import com.danielagapov.spawn.chat.api.dto.ChatMessageDTO;
import com.danielagapov.spawn.shared.events.NewCommentNotificationEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("New comment notification text")
class NewCommentNotificationEventTests {

    private final UUID senderId = UUID.randomUUID();
    private final UUID creatorId = UUID.randomUUID();
    private final UUID participantId = UUID.randomUUID();
    private final UUID activityId = UUID.randomUUID();

    private NewCommentNotificationEvent event(UUID sender, String content) {
        ChatMessageDTO message = new ChatMessageDTO(UUID.randomUUID(), content, Instant.now(), sender, activityId, List.of());
        return new NewCommentNotificationEvent(sender, "sam", activityId, "Pickup soccer", creatorId, message,
                List.of(participantId));
    }

    @Test
    @DisplayName("creator is told what the comment says")
    void creatorGetsPreview() {
        NewCommentNotificationEvent e = event(senderId, "Running 10 min late, start without me");
        assertThat(e.getTargetUserIds()).contains(creatorId, participantId);
        assertThat(e.getMessage()).isEqualTo("sam commented on Pickup soccer: Running 10 min late, start without me");
    }

    @Test
    @DisplayName("participants are told what the comment says when the creator is the sender")
    void participantsGetPreviewWhenCreatorComments() {
        NewCommentNotificationEvent e = event(creatorId, "See you all at 6");
        assertThat(e.getTargetUserIds()).containsExactly(participantId);
        assertThat(e.getMessage()).isEqualTo("sam commented on Pickup soccer: See you all at 6");
    }

    @Test
    @DisplayName("long comments are cut to 100 characters with an ellipsis")
    void longCommentsAreTruncated() {
        String longComment = "a".repeat(250);
        String message = event(senderId, longComment).getMessage();
        assertThat(message).isEqualTo("sam commented on Pickup soccer: " + "a".repeat(100) + "…");
    }

    @Test
    @DisplayName("a comment of exactly 100 characters is not cut")
    void hundredCharactersIsKept() {
        String comment = "b".repeat(100);
        assertThat(event(senderId, comment).getMessage()).endsWith(": " + comment);
    }

    @Test
    @DisplayName("line breaks and extra spaces collapse, empty comments leave off the colon")
    void whitespaceAndEmpty() {
        assertThat(NewCommentNotificationEvent.previewOf("  hi\n\nthere   friend ")).isEqualTo("hi there friend");
        assertThat(event(senderId, "   ").getMessage()).isEqualTo("sam commented on Pickup soccer");
        assertThat(event(senderId, null).getMessage()).isEqualTo("sam commented on Pickup soccer");
    }

    @Test
    @DisplayName("an emoji is never split in half at the cut")
    void emojiNotSplit() {
        String comment = "x".repeat(99) + "😀😀";
        String preview = NewCommentNotificationEvent.previewOf(comment);
        assertThat(preview).isEqualTo("x".repeat(99) + "…");
    }
}
