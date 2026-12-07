package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.dto.BoardEventDto;
import br.com.devbeise.spring_boot_kanban.dto.NotificationDto;
import br.com.devbeise.spring_boot_kanban.dto.TaskDto;
import br.com.devbeise.spring_boot_kanban.dto.TeamMemberDto;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import br.com.devbeise.spring_boot_kanban.mapper.TeamMemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Membros da equipe. A entrada acontece só pelo convite aceito
 * (TeamInvitationService.accept); a saída, por remoção do master ou por conta própria.
 * Em qualquer saída, as tasks da pessoa naquela equipe ficam sem responsável.
 */
@Service
@RequiredArgsConstructor
public class TeamMemberService {

    static final String MASTER_CANNOT_LEAVE = "Transfira o papel de master antes de sair da equipe.";

    private final TeamMemberRepository teamMemberRepository;
    private final TeamRepository teamRepository;
    private final TaskRepository taskRepository;
    private final TeamAccessService teamAccessService;
    private final NotificationService notificationService;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public List<TeamMemberDto> listMembersByTeam(Long teamId, User requester) {
        teamAccessService.requireMember(teamId, requester.getId());

        return teamMemberRepository.findAllByTeamId(teamId).stream()
                .map(TeamMemberMapper::toDto)
                .toList();
    }

    /** Só o master, e não pode remover a si mesmo. O removido é notificado. */
    @Transactional
    public void removeMember(Long teamId, Long userId, User requester) {
        teamAccessService.requireMaster(teamId, requester.getId());

        if (requester.getId().equals(userId)) {
            throw new BusinessRuleException(
                    "O master não pode remover a si mesmo. Transfira o papel de master ou exclua a equipe.");
        }

        TeamMember member = teamMemberRepository.findByTeamIdAndUserId(teamId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Membro não encontrado nesta equipe."));
        Team team = member.getTeam();

        detachMember(teamId, userId, requester);

        notificationService.createNotification(
                NotificationDto.builder()
                        .userId(userId)
                        .message("Você foi removido da equipe " + team.getName() + ".")
                        .build()
        );
    }

    /** Qualquer membro, menos o master (precisa transferir o papel antes). */
    @Transactional
    public void leaveTeam(Long teamId, User requester) {
        teamAccessService.requireMember(teamId, requester.getId());

        if (teamRepository.existsByIdAndMasterId(teamId, requester.getId())) {
            throw new BusinessRuleException(MASTER_CANNOT_LEAVE);
        }

        detachMember(teamId, requester.getId(), requester);
    }

    /**
     * One TASK_UPDATED per unassigned task (not a batch event): clients handle a single event
     * shape for every assignee change, and a member rarely holds more than a few tasks per team.
     */
    private void detachMember(Long teamId, Long userId, User actor) {
        List<TaskRepository.UnassignedTaskRow> unassigned = taskRepository.unassignUserInTeam(teamId, userId);
        teamMemberRepository.deleteByTeamIdAndUserId(teamId, userId);

        for (TaskRepository.UnassignedTaskRow row : unassigned) {
            TaskDto task = TaskDto.builder()
                    .id(row.getId())
                    .title(row.getTitle())
                    .description(row.getDescription())
                    .status(row.getStatus())
                    .teamId(teamId)
                    .build();
            eventPublisher.publishEvent(BoardEventDto.taskUpdated(task, actor.getId()));
        }
    }
}
