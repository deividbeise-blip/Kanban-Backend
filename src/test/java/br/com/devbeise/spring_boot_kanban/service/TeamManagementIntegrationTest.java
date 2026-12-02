package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.PostgresIntegrationTest;
import br.com.devbeise.spring_boot_kanban.database.model.InvitationStatus;
import br.com.devbeise.spring_boot_kanban.database.model.Notification;
import br.com.devbeise.spring_boot_kanban.database.model.Task;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamInvitation;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.NotificationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamInvitationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.dto.TaskDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercita as operações em lote contra o PostgreSQL real: ordem da exclusão
 * (chaves estrangeiras), tasks sem responsável e a constraint de status da V2.
 * Sem @Transactional de propósito: cada chamada ao service faz commit de verdade.
 */
class TeamManagementIntegrationTest extends PostgresIntegrationTest {

    @Autowired private TeamService teamService;
    @Autowired private TeamMemberService teamMemberService;
    @Autowired private TeamInvitationService invitationService;
    @Autowired private TaskService taskService;

    @Autowired private UserRepository userRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;
    @Autowired private TeamInvitationRepository invitationRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private NotificationRepository notificationRepository;

    @Test
    void deleteTeamRemovesEverythingAndKeepsDeletionNotice() {
        User master = user("Ana");
        User member = user("Bruno");
        User invited = user("Caio");
        Team team = teamWithMembers(master, member);
        Team otherTeam = teamWithMembers(master);

        Task task = task(team, member);
        Task otherTask = task(otherTeam, master);
        Notification taskNotice = notification(member, task, "Uma nova tarefa foi atribuída a você");
        Notification otherNotice = notification(master, otherTask, "Outra equipe");
        invitationRepository.save(TeamInvitation.builder().team(team).invitedUser(invited).invitedBy(master).build());

        teamService.deleteTeam(team.getId(), master);

        assertFalse(teamRepository.existsById(team.getId()));
        assertTrue(taskRepository.findAllByTeamId(team.getId()).isEmpty());
        assertTrue(teamMemberRepository.findAllByTeamId(team.getId()).isEmpty());
        assertTrue(invitationRepository.findAllByTeamIdAndStatusOrderByCreatedAtDesc(
                team.getId(), InvitationStatus.PENDING).isEmpty());
        assertFalse(notificationRepository.existsById(taskNotice.getId()));

        // outra equipe intacta
        assertTrue(teamRepository.existsById(otherTeam.getId()));
        assertTrue(taskRepository.existsById(otherTask.getId()));
        assertTrue(notificationRepository.existsById(otherNotice.getId()));

        // o membro recebeu o aviso (sem task) e ele sobreviveu à exclusão
        List<Notification> memberNotices = notificationRepository.findAllByUserId(member.getId());
        assertEquals(1, memberNotices.size());
        assertTrue(memberNotices.get(0).getMessage().contains("foi excluída"));
        assertNull(memberNotices.get(0).getTask());
        // quem excluiu não recebe aviso
        assertEquals(1, notificationRepository.findAllByUserId(master.getId()).size());
    }

    @Test
    void leaveAndRemoveLeaveTasksWithoutAssignee() {
        User master = user("Ana");
        User leaver = user("Bruno");
        User removed = user("Caio");
        Team team = teamWithMembers(master, leaver, removed);
        Task leaverTask = task(team, leaver);
        Task removedTask = task(team, removed);
        Task masterTask = task(team, master);

        teamMemberService.leaveTeam(team.getId(), leaver);
        teamMemberService.removeMember(team.getId(), removed.getId(), master);

        assertNull(taskRepository.findById(leaverTask.getId()).orElseThrow().getUser());
        assertNull(taskRepository.findById(removedTask.getId()).orElseThrow().getUser());
        assertEquals(master.getId(), taskRepository.findById(masterTask.getId()).orElseThrow().getUser().getId());
        assertEquals(1, teamMemberRepository.findAllByTeamId(team.getId()).size());

        // task sem responsável continua listando e mudando de status normalmente
        List<TaskDto> tasks = taskService.getTasksByTeam(team.getId(), null, master);
        assertEquals(3, tasks.size());
        TaskDto moved = taskService.updateStatus(leaverTask.getId(), "Doing", master);
        assertNull(moved.getUserId());
        assertNull(moved.getUserName());
    }

    @Test
    void cancelPersistsCanceledStatusAllowedByV2Constraint() {
        User master = user("Ana");
        User invited = user("Caio");
        Team team = teamWithMembers(master);
        TeamInvitation invitation = invitationRepository.save(
                TeamInvitation.builder().team(team).invitedUser(invited).invitedBy(master).build());

        invitationService.cancel(team.getId(), invitation.getId(), master);

        assertEquals(InvitationStatus.CANCELED, invitationRepository.findById(invitation.getId()).orElseThrow().getStatus());
        // o índice único parcial só vale para PENDING: dá para convidar de novo
        invitationService.invite(team.getId(), invited.getEmail(), master);
    }

    @Test
    void transferMasterKeepsOldMasterAsMember() {
        User master = user("Ana");
        User member = user("Bruno");
        Team team = teamWithMembers(master, member);

        teamService.transferMaster(team.getId(), member.getId(), master);

        assertEquals(member.getId(), teamRepository.findById(team.getId()).orElseThrow().getMaster().getId());
        assertTrue(teamMemberRepository.existsByTeamIdAndUserId(team.getId(), master.getId()));
        // agora o antigo master pode sair
        teamMemberService.leaveTeam(team.getId(), master);
        assertFalse(teamMemberRepository.existsByTeamIdAndUserId(team.getId(), master.getId()));
    }

    private User user(String name) {
        return userRepository.save(User.builder()
                .name(name)
                .email(name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com")
                .build());
    }

    private Team teamWithMembers(User master, User... others) {
        Team team = teamRepository.save(Team.builder().name("Time " + UUID.randomUUID()).master(master).build());
        teamMemberRepository.save(TeamMember.builder().team(team).user(master).joinedAt(LocalDateTime.now()).build());
        for (User other : others) {
            teamMemberRepository.save(TeamMember.builder().team(team).user(other).joinedAt(LocalDateTime.now()).build());
        }
        return team;
    }

    private Task task(Team team, User assignee) {
        return taskRepository.save(Task.builder().title("Task").status("To do").team(team).user(assignee).build());
    }

    private Notification notification(User user, Task task, String message) {
        return notificationRepository.save(Notification.builder()
                .user(user).task(task).message(message).isRead(false).createdAt(LocalDateTime.now()).build());
    }
}
