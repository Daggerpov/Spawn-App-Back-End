package com.danielagapov.spawn.user.api;

import com.danielagapov.spawn.user.api.dto.*;
import com.danielagapov.spawn.user.api.dto.FriendUser.MinimalFriendDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.RecommendedFriendUserDTO;
import com.danielagapov.spawn.user.api.dto.Profile.UserProfileInfoDTO;
import com.danielagapov.spawn.user.api.dto.ContactCrossReferenceRequestDTO;
import com.danielagapov.spawn.user.api.dto.ContactCrossReferenceResponseDTO;
import com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.auth.internal.services.IAuthService;
import com.danielagapov.spawn.social.internal.services.IBlockedUserService;
import com.danielagapov.spawn.social.internal.services.IFriendRequestService;
import com.danielagapov.spawn.shared.util.AuthenticatedUserProvider;
import com.danielagapov.spawn.media.internal.services.IS3Service;
import com.danielagapov.spawn.user.internal.services.IUserService;
import com.danielagapov.spawn.user.internal.services.IRecentlySpawnedService;
import com.danielagapov.spawn.shared.util.LoggingUtils;
import com.danielagapov.spawn.shared.util.SearchedUserResult;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController()
@RequestMapping("api/v1/users")
@Validated
public class UserController {
    private final IUserService userService;
    private final IS3Service s3Service;
    private final IBlockedUserService blockedUserService;
    private final ILogger logger;
    private final IAuthService authService;
    private final IRecentlySpawnedService recentlySpawnedService;
    private final IFriendRequestService friendRequestService;
    private final AuthenticatedUserProvider authenticatedUserProvider;

    @Autowired
    public UserController(IUserService userService, IS3Service s3Service, ILogger logger, IAuthService authService, 
                          IBlockedUserService blockedUserService, IRecentlySpawnedService recentlySpawnedService,
                          IFriendRequestService friendRequestService, AuthenticatedUserProvider authenticatedUserProvider) {
        this.friendRequestService = friendRequestService;
        this.authenticatedUserProvider = authenticatedUserProvider;
        this.userService = userService;
        this.s3Service = s3Service;
        this.blockedUserService = blockedUserService;
        this.logger = logger;
        this.authService = authService;
        this.recentlySpawnedService = recentlySpawnedService;
    }

    // full path: /api/v1/users/friends/{id}
    @GetMapping("friends/{id}")
    public ResponseEntity<List<? extends AbstractUserDTO>> getUserFriends(@PathVariable UUID id) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        try {
            List<? extends AbstractUserDTO> friends = userService.getFullFriendUsersByUserId(id);
            List<? extends AbstractUserDTO> filteredFriends = blockedUserService.filterOutBlockedUsers(friends, id);
            return new ResponseEntity<>(filteredFriends, HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found for friends retrieval: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error getting friends for user: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/friends/{userId}/{friendId}
    // Removes friendId from userId's friends (and vice versa). Only the signed-in user can remove their own friends.
    @DeleteMapping("friends/{userId}/{friendId}")
    public ResponseEntity<Void> removeFriend(@PathVariable UUID userId, @PathVariable UUID friendId) {
        UUID callerId = authenticatedUserProvider.getCurrentUserId().orElse(null);
        if (callerId == null) {
            logger.error("Unauthenticated request to remove friend " + LoggingUtils.formatUserIdInfo(friendId));
            return new ResponseEntity<>(HttpStatus.UNAUTHORIZED);
        }
        if (!callerId.equals(userId)) {
            logger.error("User " + LoggingUtils.formatUserIdInfo(callerId) + " tried to remove a friend for "
                    + LoggingUtils.formatUserIdInfo(userId));
            return new ResponseEntity<>(HttpStatus.FORBIDDEN);
        }
        try {
            boolean removed = friendRequestService.removeFriend(userId, friendId);
            return new ResponseEntity<>(removed ? HttpStatus.NO_CONTENT : HttpStatus.NOT_FOUND);
        } catch (BaseNotFoundException e) {
            logger.error("User not found while removing friend: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error removing friend " + LoggingUtils.formatUserIdInfo(friendId) + " for "
                    + LoggingUtils.formatUserIdInfo(userId) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{userId}/mutual-friends/{otherUserId}
    // Returns ALL mutual friends between the signed-in user and otherUserId (sorted by name), minus blocked users.
    @GetMapping("{userId}/mutual-friends/{otherUserId}")
    public ResponseEntity<List<MinimalFriendDTO>> getMutualFriends(@PathVariable UUID userId, @PathVariable UUID otherUserId) {
        UUID callerId = authenticatedUserProvider.getCurrentUserId().orElse(null);
        if (callerId == null) {
            logger.error("Unauthenticated request for mutual friends with " + LoggingUtils.formatUserIdInfo(otherUserId));
            return new ResponseEntity<>(HttpStatus.UNAUTHORIZED);
        }
        if (!callerId.equals(userId)) {
            logger.error("User " + LoggingUtils.formatUserIdInfo(callerId) + " tried to get mutual friends for "
                    + LoggingUtils.formatUserIdInfo(userId));
            return new ResponseEntity<>(HttpStatus.FORBIDDEN);
        }
        try {
            List<MinimalFriendDTO> mutualFriends = userService.getMutualFriends(userId, otherUserId);
            return new ResponseEntity<>(blockedUserService.filterOutBlockedUsers(mutualFriends, userId), HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found while getting mutual friends: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error getting mutual friends for " + LoggingUtils.formatUserIdInfo(userId) + " and "
                    + LoggingUtils.formatUserIdInfo(otherUserId) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/friends-minimal/{id}
    // Returns minimal friend data (id, username, name, profilePicture) to reduce memory usage
    // Use this for friend selection lists in activity creation and activity type management
    @GetMapping("friends-minimal/{id}")
    public ResponseEntity<List<MinimalFriendDTO>> getUserFriendsMinimal(@PathVariable UUID id) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        try {
            List<MinimalFriendDTO> friends = userService.getMinimalFriendUsersByUserId(id);
            List<MinimalFriendDTO> filteredFriends = blockedUserService.filterOutBlockedUsers(friends, id);
            return new ResponseEntity<>(filteredFriends, HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found for minimal friends retrieval: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error getting minimal friends for user: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{id}
    // Optional query parameter: requestingUserId - when provided, includes relationship status in response
    @GetMapping("{id}")
    public ResponseEntity<BaseUserDTO> getUser(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID requestingUserId) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        try {
            BaseUserDTO user;
            UUID callerId = authenticatedUserProvider.getCurrentUserId().orElse(null);
            if (id.equals(callerId)) {
                // The reviewer/admin account is hidden from everyone else, but must still be able to load its own profile
                user = userService.getBaseUserByIdIncludingHidden(id);
            } else if (requestingUserId != null) {
                // Include relationship status when requestingUserId is provided
                user = userService.getBaseUserByIdWithRelationship(id, requestingUserId);
            } else {
                user = userService.getBaseUserById(id);
            }
            return new ResponseEntity<>(user, HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error getting user: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{id}
    @DeleteMapping("{id}")
    public ResponseEntity<Void> deleteUser(@PathVariable UUID id) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        ResponseEntity<Void> rejected = rejectUnlessCaller(id, "delete the account of");
        if (rejected != null) return rejected;
        try {
            userService.deleteUserById(id);
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } catch (BaseNotFoundException e) {
            logger.error("User not found for deletion: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error deleting user: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/recommended-friends/{id}
    @GetMapping("recommended-friends/{id}")
    public ResponseEntity<List<RecommendedFriendUserDTO>> getRecommendedFriends(@PathVariable UUID id) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        try {
            List<RecommendedFriendUserDTO> recommendations = userService.getLimitedRecommendedFriendsForUserId(id);
            List<RecommendedFriendUserDTO> filteredRecommendations = blockedUserService.filterOutBlockedUsers(recommendations, id);
            return new ResponseEntity<>(filteredRecommendations, HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found for recommended friends: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<List<RecommendedFriendUserDTO>>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error getting recommended friends for user: " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{id}/profile-picture
    @PatchMapping("{id}/profile-picture")
    public ResponseEntity<UserDTO> updatePfp(@PathVariable UUID id, @RequestBody byte[] file) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        ResponseEntity<UserDTO> rejected = rejectUnlessCaller(id, "change the profile picture of");
        if (rejected != null) return rejected;
        try {
            UserDTO updatedUser = userService.updateProfilePicture(file, id);
            return new ResponseEntity<>(updatedUser, HttpStatus.OK);
        } catch (Exception e) {
            logger.error("Error updating profile picture for user " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{id}/optional-details
    @PostMapping("{id}/optional-details")
    public ResponseEntity<?> setOptionalDetails(@PathVariable UUID id, @RequestBody OptionalDetailsDTO optionalDetailsDTO) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        try {
            BaseUserDTO baseUserDTO = userService.setOptionalDetails(id, optionalDetailsDTO);
            return new ResponseEntity<>(baseUserDTO, HttpStatus.OK);
        } catch (Exception e) {
            logger.error("Error retrieving default profile picture: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/default-pfp
    @GetMapping("default-pfp")
    public ResponseEntity<String> getDefaultProfilePicture() {
        try {
            String defaultPfp = s3Service.getDefaultProfilePicture();
            return new ResponseEntity<>(defaultPfp, HttpStatus.OK);
        } catch (Exception e) {
            logger.error("Error retrieving default profile picture: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{id}
    @PatchMapping("{id}")
    public ResponseEntity<BaseUserDTO> updateUser(@PathVariable UUID id, @Valid @RequestBody UserUpdateDTO updateDTO) {
        if (id == null) {
            logger.error("Invalid parameter: user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        ResponseEntity<BaseUserDTO> rejected = rejectUnlessCaller(id, "update");
        if (rejected != null) return rejected;
        try {
            BaseUserDTO updatedUser = userService.updateUser(
                    id,
                    updateDTO
            );
            if (updateDTO.getUsername() != null) {
                HttpHeaders headers = authService.makeHeadersForTokens(updatedUser.getUsername());
                return ResponseEntity.ok().headers(headers).body(updatedUser);
            }
            return new ResponseEntity<>(updatedUser, HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found for update: " + LoggingUtils.formatUserIdInfo(id) + ", entity type: " + e.entityType);
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error updating user " + LoggingUtils.formatUserIdInfo(id) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/filtered/{requestingUserId}?query=searchQuery
    @GetMapping("filtered/{requestingUserId}")
    public ResponseEntity<SearchedUserResult> getRecommendedFriendsBySearch(
            @PathVariable UUID requestingUserId, 
            @RequestParam(required = false, defaultValue = "") String searchQuery) {
        try {
            SearchedUserResult result = userService.getRecommendedFriendsBySearch(requestingUserId, searchQuery);
            // Apply blocked user filtering to the users in the result
            List<SearchResultUserDTO> filteredUsers = blockedUserService.filterOutBlockedUsers(result.getUsers(), requestingUserId);
            SearchedUserResult filteredResult = new SearchedUserResult(filteredUsers);
            return new ResponseEntity<>(filteredResult, HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found for recommended friends search: " + LoggingUtils.formatUserIdInfo(requestingUserId) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error getting recommended friends by search for user: " + LoggingUtils.formatUserIdInfo(requestingUserId) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/search
    @GetMapping("search")
    public ResponseEntity<List<BaseUserDTO>> searchForUsers(
            @RequestParam(required = false, defaultValue = "") String searchQuery,
            @RequestParam(required = false) UUID requestingUserId) {
        try {
            List<BaseUserDTO> users = userService.searchByQuery(searchQuery, requestingUserId);
            // Apply blocked user filtering if requestingUserId is provided
            if (requestingUserId != null) {
                users = blockedUserService.filterOutBlockedUsers(users, requestingUserId);
            }
            return new ResponseEntity<>(users, HttpStatus.OK);
        } catch (Exception e) {
            logger.error("Error searching for users with query: " + searchQuery + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{userId}/recent-users
    @GetMapping("{userId}/recent-users")
    public ResponseEntity<List<RecentlySpawnedUserDTO>> getRecentlySpawnedWithUsers(@PathVariable UUID userId) {
        try {
            List<RecentlySpawnedUserDTO> recentUsers = recentlySpawnedService.getRecentlySpawnedWithUsers(userId);
            List<RecentlySpawnedUserDTO> filteredRecentUsers = blockedUserService.filterOutBlockedUsers(recentUsers, userId);
            return new ResponseEntity<>(filteredRecentUsers, HttpStatus.OK);
        } catch (Exception e) {
            logger.error("Error getting recently spawned with users for user: " + LoggingUtils.formatUserIdInfo(userId) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/{userId}/profile-info
    @GetMapping("{userId}/profile-info")
    public ResponseEntity<UserProfileInfoDTO> getUserProfileInfo(@PathVariable UUID userId) {
        try {
            UserProfileInfoDTO profileInfo = userService.getUserProfileInfo(userId);
            return ResponseEntity.ok(profileInfo);
        } catch (Exception e) {
            logger.error("Error getting user profile info for user: " + LoggingUtils.formatUserIdInfo(userId) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // full path: /api/v1/users/contacts/cross-reference
    @PostMapping("contacts/cross-reference")
    public ResponseEntity<ContactCrossReferenceResponseDTO> crossReferenceContacts(
            @RequestBody ContactCrossReferenceRequestDTO request) {
        if (request.getPhoneNumbers() == null || request.getPhoneNumbers().isEmpty()) {
            logger.error("Invalid request: phone numbers list is empty or null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        if (request.getRequestingUserId() == null) {
            logger.error("Invalid request: requesting user ID is null");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        
        try {
            List<BaseUserDTO> matchingUsers = userService.findUsersByPhoneNumbers(
                request.getPhoneNumbers(), 
                request.getRequestingUserId()
            );
            
            // Filter out blocked users
            List<BaseUserDTO> filteredUsers = blockedUserService.filterOutBlockedUsers(
                matchingUsers, 
                request.getRequestingUserId()
            );
            
            ContactCrossReferenceResponseDTO response = new ContactCrossReferenceResponseDTO(filteredUsers);
            return new ResponseEntity<>(response, HttpStatus.OK);
        } catch (BaseNotFoundException e) {
            logger.error("User not found for contact cross-reference: " + LoggingUtils.formatUserIdInfo(request.getRequestingUserId()) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            logger.error("Error cross-referencing contacts for user: " + LoggingUtils.formatUserIdInfo(request.getRequestingUserId()) + ": " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Returns 401 when the request isn't signed in, or 403 when the signed-in user isn't {@code id}.
     * Returns null when the caller owns {@code id} and the endpoint can go ahead.
     */
    private <T> ResponseEntity<T> rejectUnlessCaller(UUID id, String action) {
        UUID callerId = authenticatedUserProvider.getCurrentUserId().orElse(null);
        if (callerId == null) {
            logger.warn("Unauthenticated request to " + action + " " + LoggingUtils.formatUserIdInfo(id));
            return new ResponseEntity<>(HttpStatus.UNAUTHORIZED);
        }
        if (!callerId.equals(id)) {
            logger.warn("User " + LoggingUtils.formatUserIdInfo(callerId) + " tried to " + action + " "
                    + LoggingUtils.formatUserIdInfo(id));
            return new ResponseEntity<>(HttpStatus.FORBIDDEN);
        }
        return null;
    }
}
