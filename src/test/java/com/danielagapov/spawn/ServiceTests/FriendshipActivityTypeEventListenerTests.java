package com.danielagapov.spawn.ServiceTests;

import com.danielagapov.spawn.activity.internal.domain.ActivityType;
import com.danielagapov.spawn.activity.internal.repositories.IActivityTypeRepository;
import com.danielagapov.spawn.activity.internal.services.FriendshipActivityTypeEventListener;
import com.danielagapov.spawn.shared.events.UserActivityTypeEvents.FriendshipCreatedEvent;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FriendshipActivityTypeEventListenerTests {

    @Mock private IActivityTypeRepository activityTypeRepository;
    @Mock private IUserRepository userRepository;
    @Mock private CacheManager cacheManager;
    @Mock private Cache cache;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private ILogger logger;

    private FriendshipActivityTypeEventListener listener;
    private User alice;
    private User bob;

    @BeforeEach
    void setUp() {
        listener = new FriendshipActivityTypeEventListener(activityTypeRepository, userRepository, cacheManager,
                transactionManager, logger);
        ReflectionTestUtils.setField(listener, "adminUsername", "admin");
        when(cacheManager.getCache("activityTypesByUserId")).thenReturn(cache);
        alice = user("alice");
        bob = user("bob");
        when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
        when(userRepository.findById(bob.getId())).thenReturn(Optional.of(bob));
    }

    private User user(String username) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setUsername(username);
        return u;
    }

    private ActivityType type(User owner, String title) {
        ActivityType t = new ActivityType(owner, title, "x");
        t.setId(UUID.randomUUID());
        return t;
    }

    private List<ActivityType> defaults(User owner) {
        return new ArrayList<>(List.of(type(owner, "Chill"), type(owner, "Food"), type(owner, "Active"), type(owner, "Study")));
    }

    private void fire(User a, User b) {
        listener.handleFriendshipCreatedEvent(new FriendshipCreatedEvent(a.getId(), b.getId()));
    }

    @Test
    void addsEachUserToTheOthersDefaultTypes() {
        List<ActivityType> aliceTypes = defaults(alice);
        List<ActivityType> bobTypes = defaults(bob);
        when(activityTypeRepository.findActivityTypesByCreatorId(alice.getId())).thenReturn(aliceTypes);
        when(activityTypeRepository.findActivityTypesByCreatorId(bob.getId())).thenReturn(bobTypes);

        fire(alice, bob);

        aliceTypes.forEach(t -> assertEquals(List.of(bob), t.getAssociatedFriends()));
        bobTypes.forEach(t -> assertEquals(List.of(alice), t.getAssociatedFriends()));
        verify(activityTypeRepository).saveAll(aliceTypes);
        verify(activityTypeRepository).saveAll(bobTypes);
    }

    @Test
    void matchesTitlesCaseInsensitivelyAndLeavesOtherTypesUntouched() {
        ActivityType shouting = type(alice, "CHILL");
        ActivityType renamed = type(alice, "Chill out");
        ActivityType custom = type(alice, "Board games");
        ActivityType padded = type(alice, " Food");
        ActivityType untitled = type(alice, null);
        when(activityTypeRepository.findActivityTypesByCreatorId(alice.getId()))
                .thenReturn(List.of(shouting, renamed, custom, padded, untitled));
        when(activityTypeRepository.findActivityTypesByCreatorId(bob.getId())).thenReturn(List.of());

        fire(alice, bob);

        assertEquals(List.of(bob), shouting.getAssociatedFriends());
        assertTrue(renamed.getAssociatedFriends().isEmpty());
        assertTrue(custom.getAssociatedFriends().isEmpty());
        assertTrue(padded.getAssociatedFriends().isEmpty());
        assertTrue(untitled.getAssociatedFriends().isEmpty());
    }

    @Test
    void userWhoDeletedDefaultTypesGetsNothingSaved() {
        when(activityTypeRepository.findActivityTypesByCreatorId(alice.getId())).thenReturn(List.of());
        when(activityTypeRepository.findActivityTypesByCreatorId(bob.getId())).thenReturn(List.of(type(bob, "Food")));

        fire(alice, bob);

        verify(activityTypeRepository, times(1)).saveAll(any());
    }

    @Test
    void doesNotDuplicateExistingMembers() {
        ActivityType chill = type(alice, "Chill");
        chill.getAssociatedFriends().add(bob);
        ActivityType food = type(alice, "Food");
        when(activityTypeRepository.findActivityTypesByCreatorId(alice.getId())).thenReturn(List.of(chill, food));
        when(activityTypeRepository.findActivityTypesByCreatorId(bob.getId())).thenReturn(List.of());

        fire(alice, bob);
        fire(alice, bob);

        assertEquals(1, chill.getAssociatedFriends().size());
        assertEquals(1, food.getAssociatedFriends().size());
    }

    @Test
    void adminIsNeverAddedToOthersTypesNorOthersToAdminTypes() {
        User admin = user("admin");
        when(userRepository.findById(admin.getId())).thenReturn(Optional.of(admin));
        List<ActivityType> adminTypes = defaults(admin);
        List<ActivityType> aliceTypes = defaults(alice);
        when(activityTypeRepository.findActivityTypesByCreatorId(admin.getId())).thenReturn(adminTypes);
        when(activityTypeRepository.findActivityTypesByCreatorId(alice.getId())).thenReturn(aliceTypes);

        fire(admin, alice);
        fire(alice, admin);

        adminTypes.forEach(t -> assertTrue(t.getAssociatedFriends().isEmpty()));
        aliceTypes.forEach(t -> assertTrue(t.getAssociatedFriends().isEmpty()));
        verify(activityTypeRepository, never()).saveAll(any());
    }

    @Test
    void evictsActivityTypeCacheForBothUsers() {
        when(activityTypeRepository.findActivityTypesByCreatorId(any())).thenReturn(List.of());

        fire(alice, bob);

        verify(cache).evict(alice.getId());
        verify(cache).evict(bob.getId());
    }

    @Test
    void failuresAreSwallowedAndStillEvictCache() {
        when(activityTypeRepository.findActivityTypesByCreatorId(any())).thenThrow(new RuntimeException("db down"));

        assertDoesNotThrow(() -> fire(alice, bob));

        verify(logger).error(contains("db down"));
        verify(cache).evict(alice.getId());
        verify(cache).evict(bob.getId());
    }

    @Test
    void cacheFailureIsSwallowed() {
        when(cacheManager.getCache("activityTypesByUserId")).thenThrow(new RuntimeException("cache down"));
        when(activityTypeRepository.findActivityTypesByCreatorId(any())).thenReturn(List.of());

        assertDoesNotThrow(() -> fire(alice, bob));
    }
}
