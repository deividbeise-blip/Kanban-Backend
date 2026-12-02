package br.com.devbeise.spring_boot_kanban.database.repository;

import br.com.devbeise.spring_boot_kanban.database.model.Task;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;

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

    /** Tasks de quem sai/é removido da equipe ficam sem responsável. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Task t SET t.user = null WHERE t.team.id = :teamId AND t.user.id = :userId")
    int unassignUserInTeam(@Param("teamId") Long teamId, @Param("userId") Long userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Task t WHERE t.team.id = :teamId")
    int deleteAllByTeamId(@Param("teamId") Long teamId);
}
