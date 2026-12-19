package com.danielagapov.spawn.notification.internal.domain;

import com.danielagapov.spawn.shared.util.DeviceType;
import com.danielagapov.spawn.user.internal.domain.User;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.io.Serializable;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DeviceToken stores push notification tokens for users' devices.
 * Used to send push notifications to specific devices for various Activities.
 */
@Entity
@Table(name = "device_token")
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
public class DeviceToken implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String token;

    @Enumerated(EnumType.STRING)
    private DeviceType deviceType;

    @ManyToOne
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    /**
     * Comma-separated capabilities of the app build that registered this token (e.g. "feedback_history"),
     * or null for builds that don't report any. Used to hold back pushes an old build can't open.
     */
    @Column(name = "features", columnDefinition = "TEXT")
    private String features;

    public static final String FEATURE_FEEDBACK_HISTORY = "feedback_history";

    public static String joinFeatures(List<String> features) {
        if (features == null) return null;
        String joined = features.stream()
                .filter(f -> f != null && !f.isBlank())
                .map(String::trim)
                .distinct()
                .collect(Collectors.joining(","));
        return joined.isEmpty() ? null : joined;
    }

    public boolean hasFeature(String feature) {
        if (features == null || feature == null) return false;
        return Arrays.asList(features.split(",")).contains(feature);
    }
} 