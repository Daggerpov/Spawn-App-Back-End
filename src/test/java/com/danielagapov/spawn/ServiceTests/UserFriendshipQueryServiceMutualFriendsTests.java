package com.danielagapov.spawn.ServiceTests;

import com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.social.internal.domain.Friendship;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.social.internal.repositories.IFriendshipRepository;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import com.danielagapov.spawn.user.internal.services.UserFriendshipQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserFriendshipQueryServiceMutualFriendsTests {

    @Mock
    private IUserRepository userRepository;
    @Mock
    private IFriendshipRepository friendshipRepository;
    @Mock
    private ILogger logger;

    private UserFriendshipQueryService service;

    @BeforeEach
    void setUp() {
        service = new UserFriendshipQueryService(userRepository, friendshipRepository, logger);
        ReflectionTestUtils.setField(service, "adminUsername", "admin");
    }

    private User user(String username, String name) {
        return new User(UUID.randomUUID(), username, null, name, "bio", username + "@example.com");
    }

    private Friendship friendship(User a, User b) {
        Friendship f = new Friendship();
        f.setUserA(a);
        f.setUserB(b);
        return f;
    }

    @Test
    void getMutualFriends_returnsSharedFriendsSortedByName() {
        User me = user("me", "Me");
        User them = user("them", "Them");
        User zed = user("zed", "Zed");
        User amy = user("amy", "Amy");
        User onlyMine = user("mine", "Only Mine");
        when(userRepository.existsById(me.getId())).thenReturn(true);
        when(userRepository.existsById(them.getId())).thenReturn(true);
        when(friendshipRepository.findAllByUserIdBidirectional(me.getId()))
                .thenReturn(List.of(friendship(me, zed), friendship(amy, me), friendship(me, onlyMine)));
        when(friendshipRepository.findAllByUserIdBidirectional(them.getId()))
                .thenReturn(List.of(friendship(them, zed), friendship(them, amy)));
        when(userRepository.findAllById(any())).thenReturn(List.of(zed, amy));

        List<User> result = service.getMutualFriends(me.getId(), them.getId());

        assertEquals(List.of("amy", "zed"), result.stream().map(User::getUsername).toList());
    }

    @Test
    void getMutualFriends_returnsEmptyWhenNothingIsShared() {
        User me = user("me", "Me");
        User them = user("them", "Them");
        when(userRepository.existsById(any())).thenReturn(true);
        when(friendshipRepository.findAllByUserIdBidirectional(me.getId())).thenReturn(List.of(friendship(me, user("a", "A"))));
        when(friendshipRepository.findAllByUserIdBidirectional(them.getId())).thenReturn(List.of(friendship(them, user("b", "B"))));

        assertTrue(service.getMutualFriends(me.getId(), them.getId()).isEmpty());
    }

    @Test
    void getMutualFriends_throwsNotFoundForUnknownUser() {
        UUID known = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();
        when(userRepository.existsById(known)).thenReturn(true);
        when(userRepository.existsById(unknown)).thenReturn(false);

        assertThrows(BaseNotFoundException.class, () -> service.getMutualFriends(known, unknown));
    }
}
