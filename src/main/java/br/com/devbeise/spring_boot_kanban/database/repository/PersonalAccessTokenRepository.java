package br.com.devbeise.spring_boot_kanban.database.repository;

import br.com.devbeise.spring_boot_kanban.database.model.PersonalAccessToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface PersonalAccessTokenRepository extends JpaRepository<PersonalAccessToken, Long> {

    /** Used on every MCP request: one query that also loads the owner, so no second round trip. */
    @Query("SELECT t FROM PersonalAccessToken t JOIN FETCH t.user WHERE t.tokenHash = :tokenHash")
    Optional<PersonalAccessToken> findByTokenHashWithUser(@Param("tokenHash") String tokenHash);

    List<PersonalAccessToken> findAllByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(Long userId);

    long countByUserIdAndRevokedAtIsNull(Long userId);

    Optional<PersonalAccessToken> findByIdAndUserId(Long id, Long userId);

    /**
     * Single UPDATE without loading the entity. The "older than" condition makes concurrent
     * requests write at most once per throttle window.
     */
    @Modifying
    @Query("UPDATE PersonalAccessToken t SET t.lastUsedAt = :now "
            + "WHERE t.id = :id AND (t.lastUsedAt IS NULL OR t.lastUsedAt < :olderThan)")
    int touchLastUsedAt(@Param("id") Long id, @Param("now") Instant now, @Param("olderThan") Instant olderThan);
}
