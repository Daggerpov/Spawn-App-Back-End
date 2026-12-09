package com.danielagapov.spawn.analytics.internal.services;

import com.danielagapov.spawn.shared.util.ShareLinkType;
import com.danielagapov.spawn.analytics.internal.domain.ShareLink;
import com.danielagapov.spawn.analytics.internal.repositories.ShareLinkRepository;
import com.danielagapov.spawn.shared.util.ShareCodeGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Service for managing share links with human-readable codes instead of UUIDs.
 * Handles generation, resolution, and cleanup of share links.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ShareLinkService {
    
    private final ShareLinkRepository shareLinkRepository;
    private final ShareCodeGenerator shareCodeGenerator;
    
    private static final int MAX_GENERATION_RETRIES = 10;
    
    /**
     * Generate a share link for an activity
     * @param activityId The activity ID to create a share link for
     * @param startTime The activity start time
     * @param endTime The activity end time
     * @param createdAt The activity creation time
     * @return The generated share code
     */
    @Transactional
    public String generateActivityShareLink(UUID activityId, java.time.OffsetDateTime startTime, java.time.OffsetDateTime endTime, Instant createdAt) {
        // Activity links never expire: once the activity ends, the link still opens an "ended" page
        // with the host and the download links instead of a dead end.
        return generateShareLink(activityId, ShareLinkType.ACTIVITY, null);
    }
    
    /**
     * Generate a share link for a user profile
     * @param userId The user ID to create a share link for
     * @return The generated share code
     */
    @Transactional
    public String generateProfileShareLink(UUID userId) {
        return generateShareLink(userId, ShareLinkType.PROFILE, null); // Profile links don't expire
    }
    
    /**
     * Generate a share link for a given target ID and type
     * @param targetId The ID of the target (activity or user)
     * @param type The type of share link
     * @param expiresAt When the link should expire (null for no expiration)
     * @return The generated share code
     */
    @Transactional
    public String generateShareLink(UUID targetId, ShareLinkType type, Instant expiresAt) {
        // Reuse the target's existing link so the same activity or profile always shares one URL
        Optional<ShareLink> existingLink = shareLinkRepository.findByTargetIdAndType(targetId, type)
            .stream()
            .findFirst();
            
        if (existingLink.isPresent()) {
            return existingLink.get().getShareCode();
        }
        
        // Generate a unique share code
        String shareCode = shareCodeGenerator.generateUniqueShareCode(
            MAX_GENERATION_RETRIES, 
            shareLinkRepository::existsByShareCode
        );
        
        // Create and save the share link
        ShareLink shareLink = new ShareLink(shareCode, type, targetId, expiresAt);
        shareLinkRepository.save(shareLink);
        
        log.info("Generated share link: {} for {} with ID: {} (expires: {})", 
                shareCode, type, targetId, 
                expiresAt != null ? expiresAt.toString() : "never");
        return shareCode;
    }
    
    /**
     * Resolve a share code to its target ID and type
     * @param shareCode The share code to resolve
     * @return Optional containing the ShareLink if found
     */
    @Transactional(readOnly = true)
    public Optional<ShareLink> resolveShareCode(String shareCode) {
        // Ignore expiresAt: older activity links were given one, and they should keep working.
        return shareLinkRepository.findByShareCode(shareCode);
    }
    
    /**
     * Delete all share links for a specific target
     * @param targetId The target ID to delete links for
     * @param type The type of links to delete
     */
    @Transactional
    public void deleteShareLinksForTarget(UUID targetId, ShareLinkType type) {
        shareLinkRepository.deleteByTargetIdAndType(targetId, type);
        log.info("Deleted share links for {} with ID: {}", type, targetId);
    }
    
    
} 