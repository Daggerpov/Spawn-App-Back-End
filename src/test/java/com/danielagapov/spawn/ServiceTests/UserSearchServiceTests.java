package com.danielagapov.spawn.ServiceTests;

import java.util.ArrayList;
import com.danielagapov.spawn.user.api.dto.FriendUser.MinimalFriendDTO;
import com.danielagapov.spawn.social.api.dto.FetchFriendRequestDTO;

import com.danielagapov.spawn.user.api.dto.BaseUserDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.FullFriendUserDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.RecommendedFriendUserDTO;
import com.danielagapov.spawn.shared.util.UserRelationshipType;
import com.danielagapov.spawn.shared.util.UserStatus;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.activity.internal.repositories.IActivityUserRepository;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import com.danielagapov.spawn.analytics.internal.services.SearchAnalyticsService;
import com.danielagapov.spawn.social.internal.services.IBlockedUserService;
import com.danielagapov.spawn.social.internal.services.IFriendRequestService;
import com.danielagapov.spawn.user.internal.services.FuzzySearchService;
import com.danielagapov.spawn.user.internal.services.IFuzzySearchService;
import com.danielagapov.spawn.user.internal.services.IUserService;
import com.danielagapov.spawn.user.internal.services.UserSearchService;
import com.danielagapov.spawn.shared.util.SearchedUserResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class UserSearchServiceTests {

    @Mock
    private IUserRepository userRepository; // Mock repository

    @Mock
    private IActivityUserRepository activityUserRepository;

    @Mock
    private IFriendRequestService friendRequestService;

    @Mock
    private IUserService userService;

    @Mock
    private ILogger logger;

    @Mock
    private IBlockedUserService blockedUserService;

    @Mock
    private IFuzzySearchService<User> fuzzySearchService;

    @Mock
    private SearchAnalyticsService searchAnalyticsService;

    @Mock
    private com.danielagapov.spawn.user.internal.services.IUserFriendshipQueryService friendshipQueryService;

    @Mock
    private com.danielagapov.spawn.analytics.internal.repositories.IReportedContentRepository reportedContentRepository;

    @InjectMocks
    private UserSearchService userSearchService; // Core service with business logic

    // Create at least 5 users for testing
    private User user1, user2, user3, user4, user5;

    @BeforeEach
    void setUp() {
        // Assuming User has a constructor: User(UUID id, String username, String profilePicture, String name, String bio, String email)
        user1 = new User(UUID.randomUUID(), "alicej", null, "Alice Johnson", "Bio of Alice", "alice@example.com");
        user2 = new User(UUID.randomUUID(), "alicia123", null, "Alicia Jameson", "Bio of Alicia", "alicia@example.com");
        user3 = new User(UUID.randomUUID(), "bob99", null, "Bob Smith", "Bio of Bob", "bob@example.com");
        user4 = new User(UUID.randomUUID(), "albert007", null, "Albert Jones", "Bio of Albert", "albert@example.com");
        user5 = new User(UUID.randomUUID(), "alexw", null, "Alex Williams", "Bio of Alex", "alex@example.com");
        user1.setStatus(UserStatus.ACTIVE);
        user2.setStatus(UserStatus.ACTIVE);
        user3.setStatus(UserStatus.ACTIVE);
        user4.setStatus(UserStatus.ACTIVE);
        user5.setStatus(UserStatus.ACTIVE);
        
        // Mock default friendshipQueryService behavior with lenient stubbing
        lenient().when(friendshipQueryService.getAllActiveUsers()).thenReturn(List.of());
        lenient().when(friendshipQueryService.getFriendUserIdsByUserId(any())).thenReturn(List.of());
    }

    @Test
    void testSearchByQuery_ReturnsEmptyList_WhenQueryIsBlank() {
        List<BaseUserDTO> result = userSearchService.searchByQuery("", null);
        assertTrue(result.isEmpty(), "Expected an empty list for a blank query.");
    }

    @Test
    void testSearchByQuery_ReturnsEmptyList_WhenNoUsersMatchQuery() {
        // Arrange
        String searchQuery = "nonexistent";
        when(userRepository.findUsersWithPartialMatch(eq(searchQuery.toLowerCase()), any(Limit.class))).thenReturn(List.of());

        // Act
        List<BaseUserDTO> result = userSearchService.searchByQuery(searchQuery, UUID.randomUUID());

        // Assert
        assertTrue(result.isEmpty());
    }

    @Test
    void testSearchByQuery_FiltersAndRanksUsersCorrectly() {
        // Arrange
        String searchQuery = "alice";
        List<User> mockUsers = List.of(user1, user2); // user1="Alice Johnson", user2="Alicia Jameson" 
        when(userRepository.findUsersWithPartialMatch(eq(searchQuery.toLowerCase()), any(Limit.class))).thenReturn(mockUsers);

        // Mock fuzzy search to return user1 and user2 as matching results
        when(fuzzySearchService.search(eq(searchQuery), eq(mockUsers), any(), any()))
                .thenReturn(List.of(
                        new FuzzySearchService.SearchResult<>(user1, 0.9, "name", false),
                        new FuzzySearchService.SearchResult<>(user2, 0.8, "name", false)
                ));

        // Act
        List<BaseUserDTO> result = userSearchService.searchByQuery(searchQuery, UUID.randomUUID());

        // Assert
        assertFalse(result.isEmpty(), "Expected non-empty results.");
        assertEquals(2, result.size());
        assertTrue(result.stream().anyMatch(u -> u.getName().equals("Alice Johnson")));
        assertTrue(result.stream().anyMatch(u -> u.getName().equals("Alicia Jameson")));
    }

    @Test
    void testSearchByQuery_IncludesUsersIfFilteringRemovesTooManyResults() {
        // Arrange
        String searchQuery = "bob";
        List<User> mockUsers = List.of(user3); // user3 = "Bob Smith"
        when(userRepository.findUsersWithPartialMatch(eq(searchQuery.toLowerCase()), any(Limit.class))).thenReturn(mockUsers);

        // Mock fuzzy search to return user3 as a matching result
        when(fuzzySearchService.search(eq(searchQuery), eq(mockUsers), any(), any()))
                .thenReturn(List.of(
                        new FuzzySearchService.SearchResult<>(user3, 0.85, "name", false)
                ));

        // Act
        List<BaseUserDTO> result = userSearchService.searchByQuery(searchQuery, UUID.randomUUID());

        // Assert
        assertEquals(1, result.size(), "Expected Bob to be included even if filtering removes too many users.");
        assertEquals("Bob Smith", result.get(0).getName());
    }

    @Test
    void testSearchByQuery_SortsUsersByJaroWinklerDistance() {
        // Arrange
        String searchQuery = "alice";
        List<User> mockUsers = List.of(user1, user2); // user1="Alice Johnson", user2="Alicia Jameson"
        when(userRepository.findUsersWithPartialMatch(eq(searchQuery.toLowerCase()), any(Limit.class))).thenReturn(mockUsers);

        // Mock fuzzy search to return users sorted by similarity (user1 has higher score than user2)
        when(fuzzySearchService.search(eq(searchQuery), eq(mockUsers), any(), any()))
                .thenReturn(List.of(
                        new FuzzySearchService.SearchResult<>(user1, 0.95, "name", false),
                        new FuzzySearchService.SearchResult<>(user2, 0.80, "name", false)
                ));

        // Act
        List<BaseUserDTO> result = userSearchService.searchByQuery(searchQuery, UUID.randomUUID());

        // Assert
        assertFalse(result.isEmpty(), "Expected non-empty result list.");
        assertEquals(2, result.size());
        // The first result should be the one with higher similarity score
        assertEquals("Alice Johnson", result.get(0).getName());
        assertEquals("Alicia Jameson", result.get(1).getName());
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldReturnFilteredRecommendations_WhenSearchQueryIsProvided() {
        // Arrange
        UUID userId = UUID.randomUUID();
        RecommendedFriendUserDTO friend1 = new RecommendedFriendUserDTO(UUID.randomUUID(), "alice", "profile.jpg", "Alice Smith", "Bio", "alice@example.com", 1);
        RecommendedFriendUserDTO friend2 = new RecommendedFriendUserDTO(UUID.randomUUID(), "bob", "profile.jpg", "Bob Johnson", "Bio", "bob@example.com", 1);
        RecommendedFriendUserDTO friend3 = new RecommendedFriendUserDTO(UUID.randomUUID(), "charlie", "profile.jpg", "Charlie Brown", "Bio", "charlie@example.com", 1);

        // Mock all required friend request service methods
        when(friendRequestService.getIncomingFetchFriendRequestsByUserId(userId)).thenReturn(List.of());
        when(friendRequestService.getIncomingCreateFriendRequestsByUserId(userId)).thenReturn(List.of());
        when(friendRequestService.getSentFriendRequestsByUserId(userId)).thenReturn(List.of());

        // Mock fuzzy search service to return Alice Smith as a match for "Alice"
        User userObject = new User();
        userObject.setId(friend1.getId());
        userObject.setName(friend1.getName());
        userObject.setUsername(friend1.getUsername());
        FuzzySearchService.SearchResult<User> searchResult = new FuzzySearchService.SearchResult<>(userObject, 0.95, "name", false);
        when(fuzzySearchService.search(eq("Alice"), any(), any(), any())).thenReturn(List.of(searchResult));

        // Use spy to isolate the test from internal implementations
        UserSearchService spyUserSearchService = spy(userSearchService);
        doReturn(List.of(friend1, friend2, friend3)).when(spyUserSearchService).getRecommendedMutuals(userId);
        lenient().when(friendshipQueryService.getFullFriendUsersByUserId(userId)).thenReturn(List.of());

        // Act
        SearchedUserResult result = spyUserSearchService.getRecommendedFriendsBySearch(userId, "Alice");

        // Assert
        assertEquals(1, result.getUsers().size()); // Only Alice should be returned
        
        // Verify the user details and relationship type
        var searchResultUser = result.getUsers().get(0);
        assertEquals(friend1.getId(), searchResultUser.getUser().getId());
        assertEquals(friend1.getName(), searchResultUser.getUser().getName());
        assertEquals(UserRelationshipType.RECOMMENDED_FRIEND, searchResultUser.getRelationshipType());
        assertEquals(friend1.getMutualFriendCount(), searchResultUser.getMutualFriendCount());
    }

    @Test
    void getRecommendedFriendsBySearch_LeavesFriendsAndRepeatsOutOfSuggestions() {
        // #475: a friend who matched the query was suggested too, and the same person could be suggested twice
        UserSearchService spyUserSearchService = spy(userSearchService);
        UUID userId = UUID.randomUUID();
        User friend = new User();
        friend.setId(UUID.randomUUID());
        friend.setName("Priya Shah");
        friend.setUsername("priya");
        User stranger = new User();
        stranger.setId(UUID.randomUUID());
        stranger.setName("Maya Chen");
        stranger.setUsername("maya");

        when(friendRequestService.getIncomingFetchFriendRequestsByUserId(userId)).thenReturn(List.of());
        when(friendRequestService.getSentFriendRequestsByUserId(userId)).thenReturn(List.of());
        when(friendshipQueryService.getFriendUserIdsByUserId(userId)).thenReturn(List.of(friend.getId()));
        when(friendshipQueryService.getAllActiveUsers()).thenReturn(List.of(stranger));
        when(userRepository.findUsersWithPartialMatch(eq("ya"), any())).thenReturn(List.of(friend, stranger));
        when(fuzzySearchService.search(eq("ya"), any(), any(), any())).thenReturn(List.of(
                new FuzzySearchService.SearchResult<>(friend, 0.9, "name", false),
                new FuzzySearchService.SearchResult<>(stranger, 0.9, "name", false)));
        doReturn(List.of(new RecommendedFriendUserDTO(stranger.getId(), "maya", "profile.jpg", "Maya Chen", "A bio", "maya@example.com", 1)))
                .when(spyUserSearchService).getRecommendedMutuals(userId);
        when(userService.getFullFriendUsersByUserId(userId)).thenReturn(List.of(
                new FullFriendUserDTO(friend.getId(), "priya", "profile.jpg", "Priya Shah", "A bio", "priya@example.com")));

        SearchedUserResult res = spyUserSearchService.getRecommendedFriendsBySearch(userId, "ya");

        List<UUID> suggested = res.getUsers().stream()
                .filter(u -> u.getRelationshipType() == UserRelationshipType.RECOMMENDED_FRIEND)
                .map(u -> u.getUser().getId())
                .toList();
        assertEquals(List.of(stranger.getId()), suggested);
        assertTrue(res.getUsers().stream().anyMatch(u -> u.getUser().getId().equals(friend.getId())
                && u.getRelationshipType() == UserRelationshipType.FRIEND));
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldReturnAllRecommendations_WhenSearchQueryIsEmpty() {
        // Arrange
        UUID userId = UUID.randomUUID();
        RecommendedFriendUserDTO friend1 = new RecommendedFriendUserDTO(UUID.randomUUID(), "alice", "profile.jpg", "Alice Smith", "Bio", "alice@example.com", 1);
        RecommendedFriendUserDTO friend2 = new RecommendedFriendUserDTO(UUID.randomUUID(), "bob", "profile.jpg", "Bob Johnson", "Bio", "bob@example.com", 1);

        // Mock the friend request service methods
        when(friendRequestService.getIncomingFetchFriendRequestsByUserId(userId)).thenReturn(List.of());

        // Mock the userService methods that are called when searchQuery is empty
        when(userService.getLimitedRecommendedFriendsForUserId(userId)).thenReturn(List.of(friend1, friend2));
        when(userService.getFullFriendUsersByUserId(userId)).thenReturn(List.of());

        // Act
        SearchedUserResult result = userSearchService.getRecommendedFriendsBySearch(userId, "");

        // Assert
        assertEquals(2, result.getUsers().size()); // Both friends should be returned
        
        // Verify both users are present with correct relationship type
        var recommendedFriends = result.getUsers().stream()
                .filter(u -> u.getRelationshipType() == UserRelationshipType.RECOMMENDED_FRIEND)
                .toList();
        assertEquals(2, recommendedFriends.size());
        
        // Check that both friend IDs are present
        var userIds = recommendedFriends.stream()
                .map(u -> u.getUser().getId())
                .toList();
        assertTrue(userIds.contains(friend1.getId()));
        assertTrue(userIds.contains(friend2.getId()));
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldReturnEmpty_WhenNoRecommendationsMatch() {
        // Arrange
        UUID userId = UUID.randomUUID();
        RecommendedFriendUserDTO friend1 = new RecommendedFriendUserDTO(UUID.randomUUID(), "alice", "profile.jpg", "Alice Smith", "Bio", "alice@example.com", 1);
        RecommendedFriendUserDTO friend2 = new RecommendedFriendUserDTO(UUID.randomUUID(), "bob", "profile.jpg", "Bob Johnson", "Bio", "bob@example.com", 1);

        // Mock the friend request service methods
        when(friendRequestService.getIncomingFetchFriendRequestsByUserId(userId)).thenReturn(List.of());
        when(friendRequestService.getIncomingCreateFriendRequestsByUserId(userId)).thenReturn(List.of());
        when(friendRequestService.getSentFriendRequestsByUserId(userId)).thenReturn(List.of());

        // Use spy to isolate the test from internal implementations
        UserSearchService spyUserSearchService = spy(userSearchService);
        doReturn(List.of(friend1, friend2)).when(spyUserSearchService).getRecommendedMutuals(userId);
        lenient().doReturn(List.of()).when(friendshipQueryService).getFullFriendUsersByUserId(userId);

        // Act
        SearchedUserResult result = spyUserSearchService.getRecommendedFriendsBySearch(userId, "Charlie");

        // Assert
        assertEquals(0, result.getUsers().size()); // No recommendations should match
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldWorkWithQueryFullRecommendationsAndFriends() {
        UserSearchService spyUserSearchService = spy(userSearchService);
        UUID user1Id = UUID.randomUUID();
        UUID user2Id = UUID.randomUUID();
        UUID user3Id = UUID.randomUUID();
        UUID user4Id = UUID.randomUUID();
        UUID user5Id = UUID.randomUUID();
        RecommendedFriendUserDTO user2Full = new RecommendedFriendUserDTO(user2Id, "jane_doe", "profile.jpg", "Jane Doe", "A bio", "jane.doe@example.com", 1);
        RecommendedFriendUserDTO user3Full = new RecommendedFriendUserDTO(user3Id, "person", "profile.jpg", "Lorem Ipsum", "A bio", "email@e.com", 1);
        RecommendedFriendUserDTO user4Full = new RecommendedFriendUserDTO(user4Id, "LaurenIbson", "profile.jpg", "Lauren Ibson", "A bio", "lauren_ibson@e.ca", 1);

        FullFriendUserDTO user5Full = new FullFriendUserDTO(user5Id, "thatPerson", "profile.jpg", "That Person", "A bio", "thatPerson@email.com");

        // Mock fuzzy search service to return both user3Full and user5Full as matches for "person"
        User userObject3 = new User();
        userObject3.setId(user3Full.getId());
        userObject3.setName(user3Full.getName());
        userObject3.setUsername(user3Full.getUsername());
        FuzzySearchService.SearchResult<User> searchResult3 = new FuzzySearchService.SearchResult<>(userObject3, 0.95, "username", false);
        
        User userObject5 = new User();
        userObject5.setId(user5Full.getId());
        userObject5.setName(user5Full.getName());
        userObject5.setUsername(user5Full.getUsername());
        FuzzySearchService.SearchResult<User> searchResult5 = new FuzzySearchService.SearchResult<>(userObject5, 0.85, "name", false);
        
        when(fuzzySearchService.search(eq("person"), any(), any(), any())).thenReturn(List.of(searchResult3, searchResult5));

        when(friendRequestService.getIncomingFetchFriendRequestsByUserId(user1Id)).thenReturn(List.of());
        when(friendRequestService.getIncomingCreateFriendRequestsByUserId(user1Id)).thenReturn(List.of());
        when(friendRequestService.getSentFriendRequestsByUserId(user1Id)).thenReturn(List.of());
        doReturn(List.of(user2Full, user3Full, user4Full)).when(spyUserSearchService).getRecommendedMutuals(user1Id);
        when(userService.getFullFriendUsersByUserId(user1Id)).thenReturn(List.of(user5Full));

        SearchedUserResult res = spyUserSearchService.getRecommendedFriendsBySearch(user1Id, "person");
        
        // Verify that we get the expected users in the results
        assertEquals(2, res.getUsers().size());
        
        // Find the recommended friend and the actual friend in the results
        boolean foundRecommendedFriend = res.getUsers().stream()
                .anyMatch(u -> u.getUser().getId().equals(user3Full.getId()) && 
                              u.getRelationshipType() == UserRelationshipType.RECOMMENDED_FRIEND);
        boolean foundFriend = res.getUsers().stream()
                .anyMatch(u -> u.getUser().getId().equals(user5Full.getId()) && 
                              u.getRelationshipType() == UserRelationshipType.FRIEND);
        
        assertTrue(foundRecommendedFriend, "Should contain the recommended friend");
        assertTrue(foundFriend, "Should contain the actual friend");
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldWorkWithQueryFullRecommendations() {
        UserSearchService spyUserSearchService = spy(userSearchService);
        UUID user1Id = UUID.randomUUID();
        UUID user2Id = UUID.randomUUID();
        UUID user3Id = UUID.randomUUID();
        UUID user4Id = UUID.randomUUID();
        RecommendedFriendUserDTO user2Full = new RecommendedFriendUserDTO(user2Id, "jane_doe", "profile.jpg", "Jane Doe", "A bio", "jane.doe@example.com", 1);
        RecommendedFriendUserDTO user3Full = new RecommendedFriendUserDTO(user3Id, "person", "profile.jpg", "Lorem Ipsum", "A bio", "email@e.com", 1);
        RecommendedFriendUserDTO user4Full = new RecommendedFriendUserDTO(user4Id, "LaurenIbson", "profile.jpg", "Lauren Ibson", "A bio", "lauren_ibson@e.ca", 1);

        // Mock fuzzy search service to return user3Full as a match for "person"
        User userObject = new User();
        userObject.setId(user3Full.getId());
        userObject.setName(user3Full.getName());
        userObject.setUsername(user3Full.getUsername());
        FuzzySearchService.SearchResult<User> searchResult = new FuzzySearchService.SearchResult<>(userObject, 0.95, "username", false);
        when(fuzzySearchService.search(eq("person"), any(), any(), any())).thenReturn(List.of(searchResult));

        lenient().when(friendRequestService.getIncomingFetchFriendRequestsByUserId(user1Id)).thenReturn(List.of());
        lenient().when(friendRequestService.getIncomingCreateFriendRequestsByUserId(user1Id)).thenReturn(List.of());
        lenient().when(friendRequestService.getSentFriendRequestsByUserId(user1Id)).thenReturn(List.of());
        doReturn(List.of(user2Full, user3Full, user4Full)).when(spyUserSearchService).getRecommendedMutuals(user1Id);
        lenient().when(friendshipQueryService.getFullFriendUsersByUserId(user1Id)).thenReturn(List.of());

        SearchedUserResult res = spyUserSearchService.getRecommendedFriendsBySearch(user1Id, "person");
        
        // Verify that we get the expected user in the results
        assertEquals(1, res.getUsers().size());
        
        // Find the recommended friend in the results
        boolean foundRecommendedFriend = res.getUsers().stream()
                .anyMatch(u -> u.getUser().getId().equals(user3Full.getId()) && 
                              u.getRelationshipType() == UserRelationshipType.RECOMMENDED_FRIEND);
        
        assertTrue(foundRecommendedFriend, "Should contain the recommended friend");
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldHandleEmptySearchQuery() {
        // Arrange
        UUID userId = UUID.randomUUID();
        RecommendedFriendUserDTO friend = new RecommendedFriendUserDTO(UUID.randomUUID(), "alice", "profile.jpg", "Alice Smith", "Bio", "alice@example.com", 1);

        when(friendRequestService.getIncomingFetchFriendRequestsByUserId(userId)).thenReturn(List.of());

        // Mock the userService methods that are called when searchQuery is empty
        when(userService.getLimitedRecommendedFriendsForUserId(userId)).thenReturn(List.of(friend));
        when(userService.getFullFriendUsersByUserId(userId)).thenReturn(List.of());

        // Act
        SearchedUserResult result = userSearchService.getRecommendedFriendsBySearch(userId, "");

        // Assert
        assertEquals(1, result.getUsers().size());
        
        // Verify the user details and relationship type
        var searchResultUser = result.getUsers().get(0);
        assertEquals(friend.getId(), searchResultUser.getUser().getId());
        assertEquals(friend.getName(), searchResultUser.getUser().getName());
        assertEquals(UserRelationshipType.RECOMMENDED_FRIEND, searchResultUser.getRelationshipType());
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldHandleSpecialCharactersInQuery() {
        // Arrange
        UUID userId = UUID.randomUUID();

        lenient().when(friendRequestService.getIncomingFetchFriendRequestsByUserId(userId)).thenReturn(List.of());
        lenient().when(friendRequestService.getIncomingCreateFriendRequestsByUserId(userId)).thenReturn(List.of());
        lenient().when(friendRequestService.getSentFriendRequestsByUserId(userId)).thenReturn(List.of());

        UserSearchService spyUserSearchService = spy(userSearchService);
        doReturn(List.of()).when(spyUserSearchService).getRecommendedMutuals(userId);
        lenient().doReturn(List.of()).when(friendshipQueryService).getFullFriendUsersByUserId(userId);

        // Act & Assert - Should not throw exceptions for unusual search terms
        assertDoesNotThrow(() -> spyUserSearchService.getRecommendedFriendsBySearch(userId, "%^&*"));
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldFilterIncomingFriendRequests() {
        // Arrange
        UUID userId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();

        BaseUserDTO requesterInfo = new BaseUserDTO(requesterId, "David Search", "dsearch@example.com", "davidsearch", "Bio", "profile.jpg");
        FetchFriendRequestDTO friendRequest = mock(FetchFriendRequestDTO.class);
        UUID friendRequestId = UUID.randomUUID();
        when(friendRequest.getSenderUser()).thenReturn(requesterInfo);
        when(friendRequest.getId()).thenReturn(friendRequestId);

        // Mock fuzzy search service to return requesterInfo as a match for "search"
        User userObject = new User();
        userObject.setId(requesterInfo.getId());
        userObject.setName(requesterInfo.getName());
        userObject.setUsername(requesterInfo.getUsername());
        FuzzySearchService.SearchResult<User> searchResult = new FuzzySearchService.SearchResult<>(userObject, 0.95, "name", false);
        when(fuzzySearchService.search(eq("search"), any(), any(), any())).thenReturn(List.of(searchResult));

        // Mock services
        when(friendRequestService.getIncomingFetchFriendRequestsByUserId(userId)).thenReturn(List.of(friendRequest));
        when(friendRequestService.getIncomingCreateFriendRequestsByUserId(userId)).thenReturn(List.of());
        when(friendRequestService.getSentFriendRequestsByUserId(userId)).thenReturn(List.of());

        UserSearchService spyUserSearchService = spy(userSearchService);
        doReturn(List.of()).when(spyUserSearchService).getRecommendedMutuals(userId);
        when(userService.getFullFriendUsersByUserId(userId)).thenReturn(List.of());

        // Act
        SearchedUserResult result = spyUserSearchService.getRecommendedFriendsBySearch(userId, "search");

        // Assert
        assertEquals(1, result.getUsers().size());
        
        // Verify the friend request is in the results with correct relationship type
        var searchResultUser = result.getUsers().get(0);
        assertEquals(requesterInfo.getId(), searchResultUser.getUser().getId());
        assertEquals(UserRelationshipType.INCOMING_FRIEND_REQUEST, searchResultUser.getRelationshipType());
        assertEquals(friendRequestId, searchResultUser.getFriendRequestId());
    }

    @Test
    void testSearchByQuery_PartialMatchFunctionality() {
        // Arrange
        String searchQuery = "ali";
        List<User> mockUsers = List.of(user1, user2); // user1="Alice Johnson", user2="Alicia Jameson"
        when(userRepository.findUsersWithPartialMatch(eq(searchQuery.toLowerCase()), any(Limit.class))).thenReturn(mockUsers);

        // Mock fuzzy search to return both users as matching results
        when(fuzzySearchService.search(eq(searchQuery), eq(mockUsers), any(), any()))
                .thenReturn(List.of(
                        new FuzzySearchService.SearchResult<>(user1, 0.85, "name", false),
                        new FuzzySearchService.SearchResult<>(user2, 0.90, "name", false)
                ));

        // Act
        List<BaseUserDTO> result = userSearchService.searchByQuery(searchQuery, UUID.randomUUID());

        // Assert
        assertEquals(2, result.size());
        assertTrue(result.stream().anyMatch(u -> u.getName().equals("Alice Johnson")));
        assertTrue(result.stream().anyMatch(u -> u.getName().equals("Alicia Jameson")));
        
        // Verify that the partial match query was called with the correct parameters
        verify(userRepository).findUsersWithPartialMatch(eq(searchQuery.toLowerCase()), any(Limit.class));
    }

    @Test
    void testSearchByQuery_HandlesEmptyQuery() {
        // Arrange
        String searchQuery = "";

        // Act
        List<BaseUserDTO> result = userSearchService.searchByQuery(searchQuery, UUID.randomUUID());

        // Assert
        assertTrue(result.isEmpty());
        
        // Verify that the repository was not called for empty query
        verify(userRepository, never()).findUsersWithPartialMatch(any(), any());
    }

    @Test
    void testSearchByQuery_HandlesBlanksAndWhitespace() {
        // Arrange
        String searchQuery = "   ";

        // Act
        List<BaseUserDTO> result = userSearchService.searchByQuery(searchQuery, UUID.randomUUID());

        // Assert
        assertTrue(result.isEmpty());
        
        // Verify that the repository was not called for blank query
        verify(userRepository, never()).findUsersWithPartialMatch(any(), any());
    }

    @Test
    void getLimitedRecommendedFriendsForUserId_PrefersNewestUsers_WhenNoMutuals() {
        UUID userId = UUID.randomUUID();
        // 20 active users returned oldest first, like the unordered query does in prod
        List<User> users = new java.util.ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 20; i++) {
            User u = new User(UUID.randomUUID(), "user" + i, null, "User " + i, "Bio", "user" + i + "@example.com");
            u.setStatus(UserStatus.ACTIVE);
            u.setDateCreated(new java.util.Date(now - (20 - i) * 86_400_000L));
            users.add(u);
        }
        when(friendshipQueryService.getAllActiveUsers()).thenReturn(users);

        List<RecommendedFriendUserDTO> result = userSearchService.getLimitedRecommendedFriendsForUserId(userId);

        assertEquals(15, result.size());
        assertEquals(users.get(19).getId(), result.get(0).getId(), "Newest account should come first");
        var resultIds = result.stream().map(RecommendedFriendUserDTO::getId).toList();
        for (int i = 0; i < 5; i++) {
            assertFalse(resultIds.contains(users.get(i).getId()), "Oldest accounts should be pushed out");
        }
    }

    @Test
    void getLimitedRecommendedFriendsForUserId_HandlesMissingDateCreated() {
        UUID userId = UUID.randomUUID();
        User undated = new User(UUID.randomUUID(), "undated", null, "Undated", "Bio", "undated@example.com");
        undated.setStatus(UserStatus.ACTIVE);
        undated.setDateCreated(null);
        User dated = new User(UUID.randomUUID(), "dated", null, "Dated", "Bio", "dated@example.com");
        dated.setStatus(UserStatus.ACTIVE);
        dated.setDateCreated(new java.util.Date());
        when(friendshipQueryService.getAllActiveUsers()).thenReturn(List.of(undated, dated));

        List<RecommendedFriendUserDTO> result = userSearchService.getLimitedRecommendedFriendsForUserId(userId);

        assertEquals(2, result.size());
        assertEquals(dated.getId(), result.get(0).getId());
        assertEquals(undated.getId(), result.get(1).getId());
    }

    @Test
    void testExcludedUserIds_HidesBlockedReportedAndModeratorReported() {
        UUID me = UUID.randomUUID();
        UUID blocked = UUID.randomUUID(), reported = UUID.randomUUID(), modReported = UUID.randomUUID();
        org.springframework.test.util.ReflectionTestUtils.setField(userSearchService, "moderatorUsernames", List.of("daniel"));
        when(friendRequestService.getSentFriendRequestsByUserId(me)).thenReturn(List.of());
        when(friendRequestService.getIncomingCreateFriendRequestsByUserId(me)).thenReturn(List.of());
        when(blockedUserService.getBlockedUserIds(me)).thenReturn(List.of(blocked));
        when(reportedContentRepository.findReportedOwnerIdsByReporterId(me)).thenReturn(List.of(reported));
        when(reportedContentRepository.findReportedOwnerIdsByReporterUsernames(List.of("daniel"))).thenReturn(List.of(modReported));

        var excluded = userSearchService.getExcludedUserIds(me);

        assertTrue(excluded.containsAll(List.of(me, blocked, reported, modReported)));
    }

    @Test
    void getRecommendedMutuals_ShouldIncludeAtMostThreeMutualFriendsAndLoadEachFriendOnce() {
        UUID me = UUID.randomUUID();
        List<User> myFriends = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            User f = new User(UUID.randomUUID(), "friend" + i, null, "Friend " + i, "bio", "f" + i + "@example.com");
            myFriends.add(f);
        }
        User both = new User(UUID.randomUUID(), "both", null, "Both Of Them", "bio", "both@example.com");
        User onlyOne = new User(UUID.randomUUID(), "one", null, "Only One", "bio", "one@example.com");

        when(friendshipQueryService.getFriendUserIdsByUserId(me)).thenReturn(myFriends.stream().map(User::getId).toList());
        // all four friends know "both"; only the first knows "onlyOne"
        for (int i = 0; i < 4; i++) {
            List<UUID> theirs = i == 0 ? List.of(me, both.getId(), onlyOne.getId()) : List.of(me, both.getId());
            when(friendshipQueryService.getFriendUserIdsByUserId(myFriends.get(i).getId())).thenReturn(theirs);
            lenient().when(friendshipQueryService.getUserEntityById(myFriends.get(i).getId())).thenReturn(myFriends.get(i));
        }
        when(friendshipQueryService.getUserEntityById(both.getId())).thenReturn(both);
        when(friendshipQueryService.getUserEntityById(onlyOne.getId())).thenReturn(onlyOne);
        when(friendRequestService.getSentFriendRequestsByUserId(me)).thenReturn(List.of());
        when(friendRequestService.getIncomingCreateFriendRequestsByUserId(me)).thenReturn(List.of());

        List<RecommendedFriendUserDTO> result = userSearchService.getRecommendedMutuals(me);

        assertEquals(2, result.size());
        RecommendedFriendUserDTO bothDto = result.stream().filter(r -> r.getId().equals(both.getId())).findFirst().orElseThrow();
        RecommendedFriendUserDTO oneDto = result.stream().filter(r -> r.getId().equals(onlyOne.getId())).findFirst().orElseThrow();
        assertEquals(4, bothDto.getMutualFriendCount());
        assertEquals(3, bothDto.getMutualFriends().size());
        assertEquals(1, oneDto.getMutualFriendCount());
        assertEquals(List.of(myFriends.get(0).getId()), oneDto.getMutualFriends().stream().map(MinimalFriendDTO::getId).toList());
        assertEquals("friend0", oneDto.getMutualFriends().get(0).getUsername());
        // friend0 is in both previews but must be loaded only once
        verify(friendshipQueryService, times(1)).getUserEntityById(myFriends.get(0).getId());
    }

    @Test
    void getRecommendedFriendsBySearch_ShouldCarryMutualFriendsPreviewIntoSearchResults() {
        UUID userId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        MinimalFriendDTO mutual = new MinimalFriendDTO(UUID.randomUUID(), "priya", "Priya Shah", "pic.jpg");
        RecommendedFriendUserDTO candidate = new RecommendedFriendUserDTO(candidateId, "Maya Chen", "maya@example.com", "maya", "bio", null, 1, 0,
                UserRelationshipType.RECOMMENDED_FRIEND, null, List.of(mutual));
        UserSearchService spy = spy(userSearchService);
        when(userService.getLimitedRecommendedFriendsForUserId(userId)).thenReturn(List.of(candidate));
        when(userService.getFullFriendUsersByUserId(userId)).thenReturn(List.of());

        SearchedUserResult res = spy.getRecommendedFriendsBySearch(userId, "");

        assertEquals(1, res.getUsers().size());
        assertEquals(List.of(mutual), res.getUsers().get(0).getMutualFriends());
        // other relationship types default to an empty list
        assertTrue(new com.danielagapov.spawn.user.api.dto.SearchResultUserDTO(null, UserRelationshipType.FRIEND, null, null).getMutualFriends().isEmpty());
    }
}
