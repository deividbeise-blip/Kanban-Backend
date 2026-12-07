package br.com.devbeise.spring_boot_kanban.database.repository;

import br.com.devbeise.spring_boot_kanban.database.model.Task;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public interface TaskRepository extends JpaRepository<Task, Long> {

    List<Task> findAllByTitle(String title);

    List<Task> findAllByDescription(String description);

    List<Task> findAllByStatus(String status);

    List<Task> findAllByTeamId(Long teamId);

    List<Task> findAllByTeamIdAndStatus(Long teamId, String status);

    List<Task> findAllByUserId(Long userId);

    List<Task> findAllByUserIdAndStatus(Long userId, String status);

    /**
     * Tasks de quem sai/é removido da equipe ficam sem responsável.
     * PostgreSQL RETURNING gives back the changed rows in the same round trip, so the board
     * events can be built without an extra SELECT. Not @Modifying: it is run as a query that
     * returns rows. Hibernate flushes pending changes before running a native query.
     */
    @Transactional
    @Query(value = "UPDATE task SET user_id = NULL WHERE team_id = :teamId AND user_id = :userId "
            + "RETURNING id, title, description, status", nativeQuery = true)
    List<UnassignedTaskRow> unassignUserInTeam(@Param("teamId") Long teamId, @Param("userId") Long userId);

    /** A row returned by {@link #unassignUserInTeam}: the task after its assignee was cleared. */
    interface UnassignedTaskRow {
        Long getId();

        String getTitle();

        String getDescription();

        String getStatus();
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Task t WHERE t.team.id = :teamId")
    int deleteAllByTeamId(@Param("teamId") Long teamId);
}
