package com.danielagapov.spawn.activity.internal.services;

import com.danielagapov.spawn.activity.internal.domain.ActivityType;
import com.danielagapov.spawn.activity.internal.repositories.IActivityTypeRepository;
import com.danielagapov.spawn.shared.events.UserActivityTypeEvents.FriendshipCreatedEvent;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * When two users become friends, adds each to the other's four default activity types
 * (Chill, Food, Active, Study), so the create-activity flow invites friends by default.
 * <p>
 * Only types the owner still has under one of those exact titles (case-insensitive) are touched, so
 * users who deleted or renamed a default type simply don't get it. The reviewer account
 * (ADMIN_USERNAME) is never added to anyone's types and nobody is added to its types.
 * <p>
 * Runs in its own transaction and swallows every failure: it must never affect the friendship.
 */
@Service
public class FriendshipActivityTypeEventListener {

    static final Set<String> DEFAULT_TYPE_TITLES = Set.of("chill", "food", "active", "study");
    static final String ACTIVITY_TYPES_CACHE = "activityTypesByUserId";

    private final IActivityTypeRepository activityTypeRepository;
    private final IUserRepository userRepository;
    private final CacheManager cacheManager;
    private final TransactionTemplate transactionTemplate;
    private final ILogger logger;

    @Value("${ADMIN_USERNAME:admin}")
    private String adminUsername = "admin";

    public FriendshipActivityTypeEventListener(IActivityTypeRepository activityTypeRepository,
                                               IUserRepository userRepository,
                                               CacheManager cacheManager,
                                               PlatformTransactionManager transactionManager,
                                               ILogger logger) {
        this.activityTypeRepository = activityTypeRepository;
        this.userRepository = userRepository;
        this.cacheManager = cacheManager;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.logger = logger;
    }

    @EventListener
    public void handleFriendshipCreatedEvent(FriendshipCreatedEvent event) {
        try {
            transactionTemplate.executeWithoutResult(status -> addToDefaultTypes(event.userAId(), event.userBId()));
        } catch (Exception e) {
            logger.error("Failed to add new friends to default activity types (" + event.userAId() + ", "
                    + event.userBId() + "): " + e.getMessage());
        }
        // Evict outside the transaction so a stale cache is never served after the commit.
        evictCache(event.userAId());
        evictCache(event.userBId());
    }

    private void addToDefaultTypes(UUID userAId, UUID userBId) {
        Optional<User> a = userRepository.findById(userAId);
        Optional<User> b = userRepository.findById(userBId);
        if (a.isEmpty() || b.isEmpty()) {
            logger.warn("Skipping default activity type update, user not found: " + userAId + " / " + userBId);
            return;
        }
        if (isAdmin(a.get()) || isAdmin(b.get())) {
            return;
        }
        addFriendToDefaultTypes(a.get(), b.get());
        addFriendToDefaultTypes(b.get(), a.get());
    }

    private void addFriendToDefaultTypes(User owner, User friend) {
        List<ActivityType> toSave = new ArrayList<>();
        for (ActivityType type : activityTypeRepository.findActivityTypesByCreatorId(owner.getId())) {
            if (type.getTitle() == null || !DEFAULT_TYPE_TITLES.contains(type.getTitle().toLowerCase())) {
                continue;
            }
            boolean alreadyMember = type.getAssociatedFriends().stream()
                    .anyMatch(u -> friend.getId().equals(u.getId()));
            if (!alreadyMember) {
                type.getAssociatedFriends().add(friend);
                toSave.add(type);
            }
        }
        if (!toSave.isEmpty()) {
            activityTypeRepository.saveAll(toSave);
        }
    }

    private boolean isAdmin(User user) {
        return adminUsername != null && !adminUsername.isBlank() && adminUsername.equals(user.getUsername());
    }

    private void evictCache(UUID userId) {
        try {
            Cache cache = cacheManager.getCache(ACTIVITY_TYPES_CACHE);
            if (cache != null) {
                cache.evict(userId);
            }
        } catch (Exception e) {
            logger.error("Failed to evict " + ACTIVITY_TYPES_CACHE + " for " + userId + ": " + e.getMessage());
        }
    }
}
