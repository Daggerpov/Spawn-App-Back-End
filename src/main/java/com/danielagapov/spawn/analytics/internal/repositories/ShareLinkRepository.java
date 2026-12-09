package com.danielagapov.spawn.analytics.internal.repositories;

import com.danielagapov.spawn.shared.util.ShareLinkType;
import com.danielagapov.spawn.analytics.internal.domain.ShareLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ShareLinkRepository extends JpaRepository<ShareLink, UUID> {
    
    /**
     * Find a share link by its share code
     */
    Optional<ShareLink> findByShareCode(String shareCode);
    
    /**
     * Find all share links for a specific target and type
     */
    List<ShareLink> findByTargetIdAndType(UUID targetId, ShareLinkType type);
    
    /**
     * Delete all share links for a specific target
     */
    @Modifying
    @Transactional
    @Query("DELETE FROM ShareLink s WHERE s.targetId = :targetId AND s.type = :type")
    void deleteByTargetIdAndType(@Param("targetId") UUID targetId, @Param("type") ShareLinkType type);
    
    /**
     * Check if a share code already exists
     */
    boolean existsByShareCode(String shareCode);
} 