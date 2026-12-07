package com.danielagapov.spawn.user.internal.services;

import com.danielagapov.spawn.social.api.dto.CreateFriendRequestDTO;
import com.danielagapov.spawn.social.api.dto.FetchFriendRequestDTO;
import com.danielagapov.spawn.user.api.dto.BaseUserDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.FullFriendUserDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.RecommendedFriendUserDTO;
import com.danielagapov.spawn.user.api.dto.SearchResultUserDTO;
import com.danielagapov.spawn.shared.util.ParticipationStatus;
import com.danielagapov.spawn.shared.util.UserRelationshipType;
import com.danielagapov.spawn.shared.util.UserStatus;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.util.FriendUserMapper;
import com.danielagapov.spawn.user.api.dto.FriendUser.MinimalFriendDTO;
import com.danielagapov.spawn.shared.util.ProfilePictureOrdering;
import com.danielagapov.spawn.shared.util.UserMapper;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.activity.api.IActivityService;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import com.danielagapov.spawn.analytics.internal.services.SearchAnalyticsService;
import com.danielagapov.spawn.analytics.internal.repositories.IReportedContentRepository;
import com.danielagapov.spawn.social.internal.services.IBlockedUserService;
import com.danielagapov.spawn.social.internal.services.IFriendRequestService;
import com.danielagapov.spawn.shared.util.SearchedUserResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class UserSearchService implements IUserSearchService {
    private static final int MUTUAL_FRIENDS_PREVIEW_LIMIT = 3;
    /*
     * RECOMMENDED FRIENDS ALGORITHM CONFIGURATION
     * 
     * This limit controls how many recommended friends we return in total.
     * The algorithm ensures that the top 3 are always the most recommended 
     * (based on composite scoring) so that the FriendsTabView can show the 
     * most relevant suggestions before the user clicks "show all".
     * 
     * Value breakdown:
     * - 15 total recommendations provides a good balance between variety and performance
     * - Top 3 are guaranteed to be the highest scored for immediate display
     * - Remaining 12 provide additional options when user requests to see all
     */
    private static final long recommendedFriendLimit = 15L;

    private final IFriendRequestService friendRequestService;
    private final IUserService userService;
    private final IUserFriendshipQueryService friendshipQueryService;
    private final IUserRepository userRepository;
    private final IBlockedUserService blockedUserService;
    private final IActivityService activityService;
    private final IFuzzySearchService<User> fuzzySearchService;
    private final SearchAnalyticsService searchAnalyticsService;
    private final ILogger logger;
    private final IReportedContentRepository reportedContentRepository;

    // Accounts whose reports hide the reported person from everyone's recommendations.
    @Value("${spawn.moderator-usernames:daniel}")
    private List<String> moderatorUsernames;

    @Value("${ADMIN_USERNAME:admin}")
    private String adminUsername;

    public UserSearchService(IFriendRequestService friendRequestService,
                           IUserService userService,
                           IUserFriendshipQueryService friendshipQueryService,
                           IUserRepository userRepository,
                           IBlockedUserService blockedUserService,
                           IActivityService activityService,
                           IFuzzySearchService<User> fuzzySearchService,
                           SearchAnalyticsService searchAnalyticsService,
                           ILogger logger,
                           IReportedContentRepository reportedContentRepository) {
        this.friendRequestService = friendRequestService;
        this.userService = userService;
        this.friendshipQueryService = friendshipQueryService;
        this.userRepository = userRepository;
        this.blockedUserService = blockedUserService;
        this.activityService = activityService;
        this.fuzzySearchService = fuzzySearchService;
        this.searchAnalyticsService = searchAnalyticsService;
        this.logger = logger;
        this.reportedContentRepository = reportedContentRepository;
    }


    @Override
    public SearchedUserResult getRecommendedFriendsBySearch(UUID requestingUserId, String searchQuery) {
        try {
            List<SearchResultUserDTO> allUsers = new ArrayList<>();

            // Get incoming friend requests
            List<FetchFriendRequestDTO> incomingFriendRequests = friendRequestService.getIncomingFetchFriendRequestsByUserId(requestingUserId);
            
            // Filter using fuzzy search if query is provided
            if (!searchQuery.isEmpty()) {
                incomingFriendRequests = fuzzyFilterFriendRequests(incomingFriendRequests, searchQuery, true);
            }
            
            for (FetchFriendRequestDTO request : incomingFriendRequests) {
                allUsers.add(new SearchResultUserDTO(
                    request.getSenderUser(),
                    UserRelationshipType.INCOMING_FRIEND_REQUEST,
                    null,
                    request.getId()
                ));
            }

            // Get outgoing friend requests
            List<CreateFriendRequestDTO> outgoingFriendRequests = friendRequestService.getSentFriendRequestsByUserId(requestingUserId);
            
            for (CreateFriendRequestDTO request : outgoingFriendRequests) {
                User receiverUser = friendshipQueryService.getUserEntityById(request.getReceiverUserId());
                BaseUserDTO receiverUserDTO = new BaseUserDTO(
                    receiverUser.getId(),
                    receiverUser.getName(),
                    receiverUser.getEmail(),
                    receiverUser.getUsername(),
                    receiverUser.getBio(),
                    receiverUser.getProfilePictureUrlString()
                );
                
                // Use fuzzy search for filtering if query is provided
                if (searchQuery.isEmpty() || fuzzyMatchUser(receiverUserDTO, searchQuery)) {
                    allUsers.add(new SearchResultUserDTO(
                        receiverUserDTO,
                        UserRelationshipType.OUTGOING_FRIEND_REQUEST,
                        null,
                        request.getId()
                    ));
                }
            }

            List<RecommendedFriendUserDTO> recommendedFriends;
            List<FullFriendUserDTO> friends;

            // If searchQuery is empty, return all recommended friends and friends
            if (searchQuery.isEmpty()) {
                recommendedFriends = userService.getLimitedRecommendedFriendsForUserId(requestingUserId);
                friends = userService.getFullFriendUsersByUserId(requestingUserId);
            } else {
                // Suggestions leave out yourself, your friends and people with a pending request (they have
                // their own sections), and never list the same person twice (#475)
                Set<UUID> seen = new HashSet<>(getExcludedUserIds(requestingUserId));
                recommendedFriends = new ArrayList<>();
                for (User user : searchUsersByQuery(searchQuery)) {
                    if (!seen.add(user.getId())) continue;
                    UserRelationshipType relationshipStatus = determineRelationshipStatus(requestingUserId, user.getId());
                    UUID pendingFriendRequestId = getPendingFriendRequestId(requestingUserId, user.getId(), relationshipStatus);
                    recommendedFriends.add(FriendUserMapper.toDTO(user, 0, 0, relationshipStatus, pendingFriendRequestId));
                }

                if (recommendedFriends.size() < recommendedFriendLimit) {
                    // Get recommended mutual friends and filter with fuzzy search
                    fuzzyFilterRecommendedFriends(getRecommendedMutuals(requestingUserId), searchQuery).stream()
                            .filter(entry -> seen.add(entry.getId()))
                            .forEach(recommendedFriends::add);
                }

                // If not enough mutual friends, supplement with random recommendations using fuzzy search
                if (recommendedFriends.size() < recommendedFriendLimit) {
                    fuzzyFilterRecommendedFriends(getRandomRecommendations(requestingUserId), searchQuery).stream()
                            .filter(entry -> seen.add(entry.getId()))
                            .limit(recommendedFriendLimit - recommendedFriends.size())
                            .forEach(recommendedFriends::add);
                }

                // Get friends who match the search query using fuzzy search
                List<FullFriendUserDTO> allFriends = userService.getFullFriendUsersByUserId(requestingUserId);
                friends = fuzzyFilterFriends(allFriends, searchQuery);
            }

            // Add recommended friends to the unified list
            for (RecommendedFriendUserDTO recommended : recommendedFriends) {
                BaseUserDTO baseUser = new BaseUserDTO(
                    recommended.getId(),
                    recommended.getName(),
                    recommended.getEmail(),
                    recommended.getUsername(),
                    recommended.getBio(),
                    recommended.getProfilePicture()
                );
                allUsers.add(new SearchResultUserDTO(
                    baseUser,
                    UserRelationshipType.RECOMMENDED_FRIEND,
                    recommended.getMutualFriendCount(),
                    null,
                    recommended.getMutualFriends()
                ));
            }

            // Add friends to the unified list
            for (FullFriendUserDTO friend : friends) {
                BaseUserDTO baseUser = new BaseUserDTO(
                    friend.getId(),
                    friend.getName(),
                    friend.getEmail(),
                    friend.getUsername(),
                    friend.getBio(),
                    friend.getProfilePicture()
                );
                allUsers.add(new SearchResultUserDTO(
                    baseUser,
                    UserRelationshipType.FRIEND,
                    null,
                    null
                ));
            }

            return new SearchedUserResult(allUsers);
        } catch (Exception e) {
            logger.error(e.getMessage());
            throw e;
        }
    }

    @Override
    public List<RecommendedFriendUserDTO> getLimitedRecommendedFriendsForUserId(UUID userId) {
        try {
            // This method is cached at the UserService level via @Cacheable("recommendedFriends")
            // Cache is automatically invalidated when friend relationships change
            // First get mutuals-based recommendations
            List<RecommendedFriendUserDTO> recommendedFriends = getRecommendedMutuals(userId);

            // If we already have enough mutual-based recommendations, limit and return them
            if (recommendedFriends.size() >= recommendedFriendLimit) {
                return recommendedFriends.stream()
                        .limit(recommendedFriendLimit)
                        .collect(Collectors.toList());
            }

            // Otherwise, supplement with random recommendations
            List<RecommendedFriendUserDTO> randomRecommendations = getRandomRecommendations(userId);

            // Add random recommendations, avoiding duplicates
            Set<UUID> existingIds = recommendedFriends.stream()
                    .map(RecommendedFriendUserDTO::getId)
                    .collect(Collectors.toSet());

            for (RecommendedFriendUserDTO randomFriend : randomRecommendations) {
                // Skip if we've reached the limit
                if (recommendedFriends.size() >= recommendedFriendLimit) {
                    break;
                }

                // Skip if this user is already in our recommendations
                if (!existingIds.contains(randomFriend.getId())) {
                    recommendedFriends.add(randomFriend);
                    existingIds.add(randomFriend.getId());
                }
            }

            return recommendedFriends;
        } catch (Exception e) {
            logger.error(e.getMessage());
            throw e;
        }
    }

    /*
     * ENHANCED RECOMMENDATION ALGORITHM
     * 
     * This method implements a sophisticated friend recommendation system that considers 
     * multiple factors to provide the most relevant suggestions. The algorithm combines
     * mutual friends analysis with shared activity participation to create a comprehensive
     * recommendation score.
     * 
     * SCORING METHODOLOGY:
     * 
     * 1. MUTUAL FRIENDS FACTOR (Weight: 3x)
     *    - Calculates how many friends the requesting user shares with potential recommendations
     *    - Higher mutual friend count indicates existing social connections
     *    - Weighted more heavily as it's a strong indicator of social compatibility
     * 
     * 2. SHARED ACTIVITIES FACTOR (Weight: 2x)
     *    - Calculates how many activities the requesting user has participated in with potential friends
     *    - Users who have "spawned" together in activities likely share interests and compatibility
     *    - Weighted significantly as it represents actual interaction history
     * 
     * 3. COMPOSITE SCORE FORMULA:
     *    Final Score = (mutualFriends * 3) + (sharedActivities * 2)
     * 
     * RATIONALE FOR WEIGHTS:
     * - Mutual friends (3x): Strong social proof, indicates existing network connections
     * - Shared activities (2x): Demonstrates actual interaction and shared interests
     * - This weighting ensures that social connections are prioritized while still valuing
     *   direct interaction history
     * 
     * SORTING BEHAVIOR:
     * - Results are sorted by composite score in descending order
     * - This ensures the first 3 results are always the most recommended
     * - Supports the FriendsTabView requirement to show top recommendations before "show all"
     * 
     * @param userId The ID of the user requesting friend recommendations
     * @return List of recommended friends sorted by composite score (highest first)
     */
    public List<RecommendedFriendUserDTO> getRecommendedMutuals(UUID userId) {
        // Fetch the requesting user's friends
        List<UUID> requestingUserFriendIds = friendshipQueryService.getFriendUserIdsByUserId(userId);

        Set<UUID> excludedUserIds = getExcludedUserIds(userId);

        // Collect friends of friends (excluding already existing friends, sent/received requests, and self)
        // (also records WHO the mutual friends are, in the same walk)
        Map<UUID, List<UUID>> mutualFriendIdsByCandidate = getMutualFriendIds(requestingUserFriendIds, excludedUserIds);

        // Per-call cache so a friend shared by many candidates is only loaded once
        Map<UUID, MinimalFriendDTO> mutualFriendCache = new HashMap<>();

        // Map mutual friends to RecommendedFriendUserDTO with enhanced scoring
        return mutualFriendIdsByCandidate.entrySet().stream()
                .map(entry -> {
                    UUID potentialFriendId = entry.getKey();
                    int mutualFriendCount = entry.getValue().size();
                    List<MinimalFriendDTO> mutualFriendsPreview = entry.getValue().stream()
                            .limit(MUTUAL_FRIENDS_PREVIEW_LIMIT)
                            .map(friendId -> mutualFriendCache.computeIfAbsent(friendId, id ->
                                    UserMapper.toMinimalFriendDTO(friendshipQueryService.getUserEntityById(id))))
                            .collect(Collectors.toList());
                    
                    // Calculate shared activities count for this potential friend
                    int sharedActivitiesCount = getSharedActivitiesCount(userId, potentialFriendId);
                    
                    // Determine relationship status and pending friend request ID
                    UserRelationshipType relationshipStatus = determineRelationshipStatus(userId, potentialFriendId);
                    UUID pendingFriendRequestId = getPendingFriendRequestId(userId, potentialFriendId, relationshipStatus);
                    
                    User user = friendshipQueryService.getUserEntityById(potentialFriendId);
                    return FriendUserMapper.toDTO(user, mutualFriendCount, sharedActivitiesCount, relationshipStatus, pendingFriendRequestId, mutualFriendsPreview);
                })
                // Highest composite score first: (mutualFriends * 3) + (sharedActivities * 2).
                // On a tie, people with their own profile picture go first (#211).
                .sorted(Comparator.comparingInt((RecommendedFriendUserDTO friend) ->
                                (friend.getMutualFriendCount() * 3) + (friend.getSharedActivitiesCount() * 2))
                        .reversed()
                        .thenComparing(ProfilePictureOrdering.CUSTOM_PICTURE_FIRST))
                .collect(Collectors.toList());
    }

    private List<RecommendedFriendUserDTO> getRandomRecommendations(UUID userId) {
        List<RecommendedFriendUserDTO> recommendedFriends = new ArrayList<>();
        // Newest accounts first. The query has no ORDER BY, so without this the same
        // oldest accounts filled every list and recent sign-ups never showed up.
        List<User> allUsers = new ArrayList<>(friendshipQueryService.getAllActiveUsers());
        // People with their own profile picture first (#211), then newest within each group.
        allUsers.sort(ProfilePictureOrdering.CUSTOM_PICTURE_FIRST_USERS
                .thenComparing(User::getDateCreated, Comparator.nullsLast(Comparator.reverseOrder())));
        Set<UUID> excludedUserIds = getExcludedUserIds(userId);

        for (User potentialFriend : allUsers) {
            if (recommendedFriends.size() >= recommendedFriendLimit) break;
            UUID potentialFriendId = potentialFriend.getId();

            // Check if the potential friend is already excluded
            if (!excludedUserIds.contains(potentialFriendId)) {
                // Determine relationship status and pending friend request ID
                UserRelationshipType relationshipStatus = determineRelationshipStatus(userId, potentialFriendId);
                UUID pendingFriendRequestId = getPendingFriendRequestId(userId, potentialFriendId, relationshipStatus);
                
                recommendedFriends.add(FriendUserMapper.toDTO(potentialFriend, 0, 0, relationshipStatus, pendingFriendRequestId));
                // Add to excluded list to prActivity duplicates
                excludedUserIds.add(potentialFriendId);
            }
        }
        return recommendedFriends;
    }

    private Map<UUID, List<UUID>> getMutualFriendIds(List<UUID> requestingUserFriendIds, Set<UUID> excludedUserIds) {
        Map<UUID, List<UUID>> mutualFriendIds = new HashMap<>();
        for (UUID friendId : requestingUserFriendIds) {
            List<UUID> friendOfFriendIds = friendshipQueryService.getFriendUserIdsByUserId(friendId);

            for (UUID friendOfFriendId : friendOfFriendIds) {
                if (!excludedUserIds.contains(friendOfFriendId)) {
                    mutualFriendIds.computeIfAbsent(friendOfFriendId, k -> new ArrayList<>()).add(friendId);
                }
            }
        }
        return mutualFriendIds;
    }

    /*
     * SHARED ACTIVITIES CALCULATION METHOD
     * 
     * This method calculates how many activities two users have participated in together.
     * It's used as a key metric in the recommendation algorithm because users who have
     * "spawned" (participated in activities) together are likely to be good friend recommendations.
     * 
     * Algorithm:
     * 1. Get all activities where the requesting user has participated (status = PARTICIPATING)
     * 2. For each activity, check if the potential friend also participated
     * 3. Count the number of shared activities
     * 
     * Why this matters:
     * - Users who frequently attend activities together likely have shared interests
     * - Past participation indicates compatibility and mutual enjoyment
     * - This metric complements mutual friends to provide more accurate recommendations
     * 
     * @param requestingUserId The ID of the user requesting recommendations
     * @param potentialFriendId The ID of the potential friend to check shared activities with
     * @return The number of activities both users have participated in together
     */
    private int getSharedActivitiesCount(UUID requestingUserId, UUID potentialFriendId) {
        try {
            // Use the IActivityService to get shared activities count
            return activityService.getSharedActivitiesCount(requestingUserId, potentialFriendId, ParticipationStatus.participating);
        } catch (Exception e) {
            logger.error("Error calculating shared activities between users " + requestingUserId + " and " + potentialFriendId + ": " + e.getMessage());
            return 0;
        }
    }

    /**
     * Helper method to filter a list of FullFriendUserDTO objects using fuzzy search
     */
    private List<FullFriendUserDTO> fuzzyFilterFriends(List<FullFriendUserDTO> friends, String searchQuery) {
        if (searchQuery.isEmpty()) return friends;
        
        // Convert to User objects for fuzzy search
        List<User> userObjects = friends.stream()
                .map(friend -> {
                    User user = new User();
                    user.setId(friend.getId());
                    user.setName(friend.getName());
                    user.setUsername(friend.getUsername());
                    return user;
                })
                .collect(Collectors.toList());
        
        // Use fuzzy search service
        List<FuzzySearchService.SearchResult<User>> searchResults = fuzzySearchService.search(
                searchQuery,
                userObjects,
                User::getName,
                User::getUsername
        );
        
        // Convert back to FullFriendUserDTO, maintaining the original objects
        Set<UUID> matchedUserIds = searchResults.stream()
                .map(result -> result.getItem().getId())
                .collect(Collectors.toSet());
        
        return friends.stream()
                .filter(friend -> matchedUserIds.contains(friend.getId()))
                .collect(Collectors.toList());
    }
    
    /**
     * Helper method to filter a list of RecommendedFriendUserDTO objects using fuzzy search
     */
    private List<RecommendedFriendUserDTO> fuzzyFilterRecommendedFriends(List<RecommendedFriendUserDTO> recommendedFriends, String searchQuery) {
        if (searchQuery.isEmpty()) return recommendedFriends;
        
        // Convert to User objects for fuzzy search
        List<User> userObjects = recommendedFriends.stream()
                .map(recommended -> {
                    User user = new User();
                    user.setId(recommended.getId());
                    user.setName(recommended.getName());
                    user.setUsername(recommended.getUsername());
                    return user;
                })
                .collect(Collectors.toList());
        
        // Use fuzzy search service
        List<FuzzySearchService.SearchResult<User>> searchResults = fuzzySearchService.search(
                searchQuery,
                userObjects,
                User::getName,
                User::getUsername
        );
        
        // Convert back to RecommendedFriendUserDTO, maintaining the original objects
        Set<UUID> matchedUserIds = searchResults.stream()
                .map(result -> result.getItem().getId())
                .collect(Collectors.toSet());
        
        return recommendedFriends.stream()
                .filter(recommended -> matchedUserIds.contains(recommended.getId()))
                .collect(Collectors.toList());
    }
    
    /**
     * Helper method to filter a list of FetchFriendRequestDTO objects using fuzzy search
     */
    private List<FetchFriendRequestDTO> fuzzyFilterFriendRequests(List<FetchFriendRequestDTO> friendRequests, String searchQuery, boolean isSenderUser) {
        if (searchQuery.isEmpty()) return friendRequests;
        
        // Convert to User objects for fuzzy search
        List<User> userObjects = friendRequests.stream()
                .map(request -> {
                    BaseUserDTO userDTO = request.getSenderUser();
                    User user = new User();
                    user.setId(userDTO.getId());
                    user.setName(userDTO.getName());
                    user.setUsername(userDTO.getUsername());
                    return user;
                })
                .collect(Collectors.toList());
        
        // Use fuzzy search service
        List<FuzzySearchService.SearchResult<User>> searchResults = fuzzySearchService.search(
                searchQuery,
                userObjects,
                User::getName,
                User::getUsername
        );
        
        // Convert back to FetchFriendRequestDTO, maintaining the original objects
        Set<UUID> matchedUserIds = searchResults.stream()
                .map(result -> result.getItem().getId())
                .collect(Collectors.toSet());
        
        return friendRequests.stream()
                .filter(request -> matchedUserIds.contains(request.getSenderUser().getId()))
                .collect(Collectors.toList());
    }
    
    /**
     * Helper method to check if a single user matches the search query using fuzzy search
     */
    private boolean fuzzyMatchUser(BaseUserDTO user, String searchQuery) {
        if (searchQuery.isEmpty()) return true;
        
        // Convert to User object for fuzzy search
        User userObject = new User();
        userObject.setId(user.getId());
        userObject.setName(user.getName());
        userObject.setUsername(user.getUsername());
        
        // Use fuzzy search service
        List<FuzzySearchService.SearchResult<User>> searchResults = fuzzySearchService.search(
                searchQuery,
                List.of(userObject),
                User::getName,
                User::getUsername
        );
        
        return !searchResults.isEmpty();
    }

    // Create a set of the requesting user's friends, users they've sent requests to, users they've received requests from, and self for quick lookup
    public Set<UUID> getExcludedUserIds(UUID userId) {
        // Fetch the requesting user's friends
        List<UUID> requestingUserFriendIds = friendshipQueryService.getFriendUserIdsByUserId(userId);

        // Fetch users who have already received a friend request from the user
        List<UUID> sentFriendRequestReceiverUserIds = friendRequestService.getSentFriendRequestsByUserId(userId)
                .stream()
                .map(CreateFriendRequestDTO::getReceiverUserId)
                .toList();

        // Map mutual friends to RecommendedFriendUserDTO
        List<UUID> receivedFriendRequestSenderUserIds = friendRequestService.getIncomingCreateFriendRequestsByUserId(userId)
                .stream()
                .map(CreateFriendRequestDTO::getSenderUserId)
                .toList();

        // Create a set of the requesting user's friends, users they've sent requests to, users they've received requests from, and self for quick lookup
        Set<UUID> excludedUserIds = new HashSet<>(requestingUserFriendIds);
        excludedUserIds.addAll(sentFriendRequestReceiverUserIds);
        excludedUserIds.addAll(receivedFriendRequestSenderUserIds);
        excludedUserIds.add(userId); // Exclude self
        
        // Exclude admin user from being shown to front-end users
        try {
            Optional<User> adminUser = userRepository.findByUsername(adminUsername);
            if (adminUser.isPresent()) {
                excludedUserIds.add(adminUser.get().getId());
            }
        } catch (Exception e) {
            logger.warn("Could not find admin user to exclude: " + e.getMessage());
        }
        
        // Hide people this user blocked or reported, and anyone a Spawn moderator reported.
        try {
            excludedUserIds.addAll(blockedUserService.getBlockedUserIds(userId));
            excludedUserIds.addAll(reportedContentRepository.findReportedOwnerIdsByReporterId(userId));
            if (moderatorUsernames != null && !moderatorUsernames.isEmpty()) {
                excludedUserIds.addAll(reportedContentRepository.findReportedOwnerIdsByReporterUsernames(moderatorUsernames));
            }
        } catch (Exception e) {
            logger.warn("Could not load blocked/reported users to exclude: " + e.getMessage());
        }

        return excludedUserIds;
    }

    @Override
    public List<BaseUserDTO> searchByQuery(String searchQuery, UUID requestingUserId) {
        List<User> users = searchUsersByQuery(searchQuery);
        
        // For general user search, only exclude self and admin users, not friends or friend requests
        if (requestingUserId != null) {
            Set<UUID> excludedUserIds = new HashSet<>();
            excludedUserIds.add(requestingUserId); // Exclude self
            
            // Exclude admin user from being shown to front-end users
            try {
                Optional<User> adminUser = userRepository.findByUsername(adminUsername);
                if (adminUser.isPresent()) {
                    excludedUserIds.add(adminUser.get().getId());
                }
            } catch (Exception e) {
                logger.warn("Could not find admin user to exclude: " + e.getMessage());
            }
            
            users = users.stream()
                    .filter(user -> !excludedUserIds.contains(user.getId()) && user.getStatus() == UserStatus.ACTIVE)
                    .collect(Collectors.toList());
        }
        
        // Return BaseUserDTOs
        return UserMapper.toDTOList(users);
    }

    private List<User> searchUsersByQuery(String searchQuery) {
        // If query is empty do nothing
        if (searchQuery.isBlank()) return Collections.emptyList();

        long startTime = System.currentTimeMillis();

        // First get users that contain the search query anywhere in their name or username
        // This is more flexible than just using the first character
        List<User> users = userRepository.findUsersWithPartialMatch(searchQuery.toLowerCase(), Limit.of(100));

        // If no results were returned, then return early with empty list
        if (users.isEmpty()) return Collections.emptyList();

        // Use the enhanced fuzzy search service
        List<FuzzySearchService.SearchResult<User>> searchResults = fuzzySearchService.search(
                searchQuery,
                users,
                User::getName,        // Name extractor
                User::getUsername     // Username extractor
        );

        // Record analytics data
        long processingTime = System.currentTimeMillis() - startTime;
        searchAnalyticsService.recordSearchResults(searchQuery, processingTime, users.size(), searchResults);

        // Extract just the User objects from the search results
        return searchResults.stream()
                .map(FuzzySearchService.SearchResult::getItem)
                .collect(Collectors.toList());
    }

    /**
     * Determines the relationship status between the requesting user and a potential friend.
     * 
     * @param requestingUserId The ID of the user requesting recommendations
     * @param potentialFriendId The ID of the potential friend
     * @return UserRelationshipType representing the current relationship status
     */
    private UserRelationshipType determineRelationshipStatus(UUID requestingUserId, UUID potentialFriendId) {
        try {
            // Check if they are already friends
            if (friendshipQueryService.isUserFriendOfUser(requestingUserId, potentialFriendId)) {
                return UserRelationshipType.FRIEND;
            }
            
            // Check for outgoing friend request (requesting user sent to potential friend)
            List<CreateFriendRequestDTO> outgoingRequests = friendRequestService.getSentFriendRequestsByUserId(requestingUserId);
            boolean hasOutgoingRequest = outgoingRequests.stream()
                    .anyMatch(request -> request.getReceiverUserId().equals(potentialFriendId));
            
            if (hasOutgoingRequest) {
                return UserRelationshipType.OUTGOING_FRIEND_REQUEST;
            }
            
            // Check for incoming friend request (potential friend sent to requesting user)
            List<CreateFriendRequestDTO> incomingRequests = friendRequestService.getIncomingCreateFriendRequestsByUserId(requestingUserId);
            boolean hasIncomingRequest = incomingRequests.stream()
                    .anyMatch(request -> request.getSenderUserId().equals(potentialFriendId));
            
            if (hasIncomingRequest) {
                return UserRelationshipType.INCOMING_FRIEND_REQUEST;
            }
            
            // Default to recommended friend if no existing relationship
            return UserRelationshipType.RECOMMENDED_FRIEND;
            
        } catch (Exception e) {
            logger.error("Error determining relationship status between users " + requestingUserId + " and " + potentialFriendId + ": " + e.getMessage());
            return UserRelationshipType.RECOMMENDED_FRIEND;
        }
    }
    
    /**
     * Gets the pending friend request ID if there is one between the users.
     * 
     * @param requestingUserId The ID of the user requesting recommendations
     * @param potentialFriendId The ID of the potential friend
     * @param relationshipStatus The current relationship status
     * @return UUID of the pending friend request, or null if none exists
     */
    private UUID getPendingFriendRequestId(UUID requestingUserId, UUID potentialFriendId, UserRelationshipType relationshipStatus) {
        try {
            if (relationshipStatus == UserRelationshipType.OUTGOING_FRIEND_REQUEST) {
                // Find the outgoing request ID
                List<CreateFriendRequestDTO> outgoingRequests = friendRequestService.getSentFriendRequestsByUserId(requestingUserId);
                return outgoingRequests.stream()
                        .filter(request -> request.getReceiverUserId().equals(potentialFriendId))
                        .map(CreateFriendRequestDTO::getId)
                        .findFirst()
                        .orElse(null);
            } else if (relationshipStatus == UserRelationshipType.INCOMING_FRIEND_REQUEST) {
                // Find the incoming request ID
                List<CreateFriendRequestDTO> incomingRequests = friendRequestService.getIncomingCreateFriendRequestsByUserId(requestingUserId);
                return incomingRequests.stream()
                        .filter(request -> request.getSenderUserId().equals(potentialFriendId))
                        .map(CreateFriendRequestDTO::getId)
                        .findFirst()
                        .orElse(null);
            }
            
            return null;
        } catch (Exception e) {
            logger.error("Error getting pending friend request ID between users " + requestingUserId + " and " + potentialFriendId + ": " + e.getMessage());
            return null;
        }
    }

}
