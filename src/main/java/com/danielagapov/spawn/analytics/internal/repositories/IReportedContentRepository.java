package com.danielagapov.spawn.analytics.internal.repositories;

import com.danielagapov.spawn.shared.util.EntityType;
import com.danielagapov.spawn.shared.util.ReportType;
import com.danielagapov.spawn.analytics.internal.domain.ReportedContent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface IReportedContentRepository extends JpaRepository<ReportedContent, UUID> {
    List<ReportedContent> getAllByContentTypeAndReportType(EntityType contentType, ReportType reportType);

    List<ReportedContent> getAllByReportType(ReportType reportType);

    List<ReportedContent> getAllByContentType(EntityType contentType);

    List<ReportedContent> getAllByReporterId(UUID reporterId);

    List<ReportedContent> getAllByContentOwnerId(UUID reporterId);

    /** Owners of anything this person reported. */
    @Query("SELECT DISTINCT r.contentOwner.id FROM ReportedContent r WHERE r.reporter.id = :reporterId")
    List<UUID> findReportedOwnerIdsByReporterId(@Param("reporterId") UUID reporterId);

    /** Owners of anything reported by the given usernames (Spawn moderators). */
    @Query("SELECT DISTINCT r.contentOwner.id FROM ReportedContent r WHERE LOWER(r.reporter.username) IN :usernames")
    List<UUID> findReportedOwnerIdsByReporterUsernames(@Param("usernames") List<String> usernames);
}
