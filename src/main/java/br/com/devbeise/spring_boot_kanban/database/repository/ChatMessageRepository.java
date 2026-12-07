package br.com.devbeise.spring_boot_kanban.database.repository;

import br.com.devbeise.spring_boot_kanban.database.model.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    Optional<ChatMessage> findByIdAndTeamId(Long id, Long teamId);

    /** Newest messages of a team. The sender is fetched in the same query to avoid N+1. */
    @Query("""
            SELECT m FROM ChatMessage m JOIN FETCH m.sender
            WHERE m.team.id = :teamId
            ORDER BY m.createdAt DESC, m.id DESC
            """)
    List<ChatMessage> findLatest(@Param("teamId") Long teamId, Pageable pageable);

    /**
     * Messages strictly older than the cursor message (keyset pagination on created_at, id).
     * The id breaks ties between messages with the same timestamp.
     */
    @Query("""
            SELECT m FROM ChatMessage m JOIN FETCH m.sender
            WHERE m.team.id = :teamId
              AND (m.createdAt < :createdAt OR (m.createdAt = :createdAt AND m.id < :id))
            ORDER BY m.createdAt DESC, m.id DESC
            """)
    List<ChatMessage> findOlderThan(@Param("teamId") Long teamId,
                                    @Param("createdAt") Instant createdAt,
                                    @Param("id") Long id,
                                    Pageable pageable);
}
