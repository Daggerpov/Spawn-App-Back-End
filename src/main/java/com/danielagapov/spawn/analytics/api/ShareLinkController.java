package com.danielagapov.spawn.analytics.api;

import com.danielagapov.spawn.activity.api.dto.FullFeedActivityDTO;
import com.danielagapov.spawn.user.api.dto.BaseUserDTO;
import com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException;
import com.danielagapov.spawn.shared.util.ShareLinkType;
import com.danielagapov.spawn.analytics.internal.domain.ShareLink;
import com.danielagapov.spawn.activity.internal.services.ActivityService;
import com.danielagapov.spawn.analytics.internal.services.ShareLinkService;
import com.danielagapov.spawn.user.internal.services.IUserInterestService;
import com.danielagapov.spawn.user.internal.services.IUserStatsService;
import com.danielagapov.spawn.user.internal.services.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Controller for managing share links with human-readable codes
 */
@RestController
@RequestMapping("/api/v1/share")
@RequiredArgsConstructor
@Slf4j
public class ShareLinkController {
    
    private final ShareLinkService shareLinkService;
    private final ActivityService activityService;
    private final UserService userService;
    private final ObjectMapper objectMapper;
    private final IUserStatsService userStatsService;
    private final IUserInterestService userInterestService;
    
    /**
     * Generate a share code for an activity
     * @param activityId The activity ID
     * @return Share code response
     */
    @PostMapping("/activity/{activityId}")
    public ResponseEntity<Map<String, String>> generateActivityShareCode(@PathVariable UUID activityId) {
        try {
            // Get the activity DTO to access start and end times
            com.danielagapov.spawn.activity.api.dto.ActivityDTO activity = activityService.getActivityById(activityId);
            if (activity == null) {
                return ResponseEntity.notFound().build();
            }
            
            String shareCode = shareLinkService.generateActivityShareLink(activityId, activity.getStartTime(), activity.getEndTime(), activity.getCreatedAt());
            
            Map<String, String> response = new HashMap<>();
            response.put("shareCode", shareCode);
            response.put("shareUrl", "https://getspawn.com/activity/" + shareCode);
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Error generating activity share code for ID: {}", activityId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    /**
     * Generate a share code for a user profile
     * @param userId The user ID
     * @return Share code response
     */
    @PostMapping("/profile/{userId}")
    public ResponseEntity<Map<String, String>> generateProfileShareCode(@PathVariable UUID userId) {
        try {
            com.danielagapov.spawn.user.api.dto.UserDTO user = userService.getUserById(userId);
            if (user == null) {
                return ResponseEntity.notFound().build();
            }
            
            String shareCode = shareLinkService.generateProfileShareLink(userId);
            
            Map<String, String> response = new HashMap<>();
            response.put("shareCode", shareCode);
            response.put("shareUrl", "https://getspawn.com/profile/" + shareCode);
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Error generating profile share code for ID: {}", userId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    /**
     * Resolve a share code to get activity details
     * @param shareCode The share code to resolve
     * @return Activity details if found and valid
     */
    @GetMapping("/activity/{shareCode}")
    public ResponseEntity<JsonNode> resolveActivityShareCode(@PathVariable String shareCode) {
        try {
            Optional<UUID> target = resolveTarget(shareCode, ShareLinkType.ACTIVITY);
            if (target.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
            UUID activityId = target.get();
            
            // Get the activity details (an ended activity still resolves, with isExpired set)
            FullFeedActivityDTO activity;
            try {
                activity = activityService.getFullActivityById(activityId, null);
            } catch (BaseNotFoundException e) {
                activity = null;
            }
            if (activity == null) {
                // Activity was deleted, clean up the share link
                shareLinkService.deleteShareLinksForTarget(activityId, ShareLinkType.ACTIVITY);
                return ResponseEntity.notFound().build();
            }
            
            ObjectNode body = toPublicActivity(activity);
            addCreatorProfileShareCode(body, activity);
            return ResponseEntity.ok(body);
        } catch (Exception e) {
            log.error("Error resolving activity share code: {}", shareCode, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    /**
     * Resolve a share code to get user profile details
     * @param shareCode The share code to resolve
     * @return User profile details if found and valid
     */
    @GetMapping("/profile/{shareCode}")
    public ResponseEntity<BaseUserDTO> resolveProfileShareCode(@PathVariable String shareCode) {
        try {
            Optional<UUID> target = resolveTarget(shareCode, ShareLinkType.PROFILE);
            if (target.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
            UUID userId = target.get();
            
            // Get the user profile details - need to create a BaseUserDTO from UserDTO
            com.danielagapov.spawn.user.api.dto.UserDTO user;
            try {
                user = userService.getUserById(userId);
            } catch (BaseNotFoundException e) {
                user = null;
            }
            if (user == null) {
                // User was deleted, clean up the share link
                shareLinkService.deleteShareLinksForTarget(userId, ShareLinkType.PROFILE);
                return ResponseEntity.notFound().build();
            }
            
            // Convert UserDTO to BaseUserDTO. This endpoint is public, so the email is left out.
            BaseUserDTO baseUser = new BaseUserDTO(user.getId(), user.getName(), null, user.getUsername(), user.getBio(), user.getProfilePicture(), user.getHasCompletedOnboarding());
            
            return ResponseEntity.ok(baseUser);
        } catch (Exception e) {
            log.error("Error resolving profile share code: {}", shareCode, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    /**
     * Public extras for a shared profile, used by getspawn.com's link previews: the
     * profile's activity stats (spawns made/joined, people met) and interests.
     * @param shareCode The profile share code
     * @return {"stats": {...}, "interests": [...]}
     */
    @GetMapping("/profile/{shareCode}/highlights")
    public ResponseEntity<Map<String, Object>> resolveProfileHighlights(@PathVariable String shareCode) {
        try {
            Optional<UUID> target = resolveTarget(shareCode, ShareLinkType.PROFILE);
            if (target.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
            UUID userId = target.get();
            Map<String, Object> response = new HashMap<>();
            response.put("stats", userStatsService.getUserStats(userId));
            response.put("interests", userInterestService.getUserInterests(userId));
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Error resolving profile highlights for share code: {}", shareCode, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * Check if a share code is valid and get basic info about what it points to
     * @param shareCode The share code to check
     * @return Basic information about the share code
     */
    @GetMapping("/validate/{shareCode}")
    public ResponseEntity<Map<String, Object>> validateShareCode(@PathVariable String shareCode) {
        try {
            Optional<ShareLink> shareLink = shareLinkService.resolveShareCode(shareCode);
            
            if (shareLink.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
            
            ShareLink link = shareLink.get();
            Map<String, Object> response = new HashMap<>();
            response.put("valid", true);
            response.put("type", link.getType().toString().toLowerCase());
            response.put("targetId", link.getTargetId());
            response.put("expiresAt", link.getExpiresAt());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Error validating share code: {}", shareCode, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * Share-code lookups are public (anyone with the link), so strip what only the people in the
     * activity should see: everyone's email, the invite list and the chat. Works on a JSON copy so a
     * cached DTO is never modified.
     */
    private ObjectNode toPublicActivity(FullFeedActivityDTO activity) {
        ObjectNode node = objectMapper.valueToTree(activity);
        node.remove("chatMessages");
        node.remove("invitedUsers");
        removeEmail(node.get("creatorUser"));
        JsonNode participants = node.get("participantUsers");
        if (participants != null && participants.isArray()) {
            participants.forEach(this::removeEmail);
        }
        return node;
    }

    /**
     * The activity or user a link points to. Accepts a share code, or a raw UUID: older app
     * versions (and the Android app) share getspawn.com/activity/&lt;uuid&gt; and /profile/&lt;uuid&gt; links.
     * Empty when the code is unknown or belongs to the other type.
     */
    private Optional<UUID> resolveTarget(String codeOrId, ShareLinkType type) {
        Optional<ShareLink> link = shareLinkService.resolveShareCode(codeOrId);
        if (link.isPresent()) {
            return link.get().getType() == type ? Optional.of(link.get().getTargetId()) : Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(codeOrId));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Adds the host's profile share code, so the shared page can offer "Add <host> on Spawn".
     * Best effort: the activity still resolves if this fails.
     */
    private void addCreatorProfileShareCode(ObjectNode body, FullFeedActivityDTO activity) {
        if (activity.getCreatorUser() == null || activity.getCreatorUser().getId() == null) {
            return;
        }
        try {
            body.put("creatorProfileShareCode", shareLinkService.generateProfileShareLink(activity.getCreatorUser().getId()));
        } catch (Exception e) {
            log.warn("Could not add the host's profile share code for activity {}", activity.getId(), e);
        }
    }

    private void removeEmail(JsonNode user) {
        if (user instanceof ObjectNode userNode) {
            userNode.remove("email");
        }
    }
}
