package com.danielagapov.spawn.analytics.internal.domain;

import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.shared.util.FeedbackType;
import com.danielagapov.spawn.user.internal.domain.User;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.io.Serializable;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
public class FeedbackSubmission implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private UUID id;

    @Enumerated(EnumType.STRING)
    private FeedbackType type;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "from_user_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private User fromUser;


    @Column
    private String fromUserEmail;
    private OffsetDateTime submittedAt;

    @Enumerated(EnumType.STRING)
    private FeedbackStatus status = FeedbackStatus.PENDING;

    @Column(columnDefinition = "TEXT")
    private String resolutionComment;

    @Column(columnDefinition = "TEXT")
    private String message;
    
    @Column
    private String imageUrl;

    /** When the status last became RESOLVED; null while not resolved (or if it was resolved by a raw SQL update). */
    @Column
    private OffsetDateTime resolvedAt;

    /**
     * When the "your feedback was resolved" push was handled (sent, or deliberately skipped for a test entry).
     * Null while resolved feedback is still waiting for a device that can show the feedback list.
     */
    @Column
    private OffsetDateTime resolutionNotifiedAt;

    /** When an admin archived this item (hidden from the admin lists); null when not archived. */
    @Column
    private OffsetDateTime archivedAt;

    @PrePersist
    public void prePersist() {
        if (this.submittedAt == null) {
            this.submittedAt = OffsetDateTime.now();
        }
        if (this.status == null) {
            this.status = FeedbackStatus.PENDING;
        }
    }
}
