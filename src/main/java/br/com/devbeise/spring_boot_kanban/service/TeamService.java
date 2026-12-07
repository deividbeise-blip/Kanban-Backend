package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.NotificationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamInvitationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.dto.BoardEventDto;
import br.com.devbeise.spring_boot_kanban.dto.NotificationDto;
import br.com.devbeise.spring_boot_kanban.dto.TeamDto;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import br.com.devbeise.spring_boot_kanban.mapper.TeamMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TeamService {

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final TeamInvitationRepository invitationRepository;
    private final TaskRepository taskRepository;
    private final NotificationRepository notificationRepository;
    private final TeamAccessService teamAccessService;
    private final NotificationService notificationService;
    private final ApplicationEventPublisher eventPublisher;

    /** Quem cria a equipe vira o master e já entra como membro. */
    @Transactional
    public TeamDto createTeam(TeamDto dto, User master) {
        Team savedTeam = teamRepository.save(Team.builder()
                .name(dto.getName())
                .master(master)
                .build());

        teamMemberRepository.save(TeamMember.builder()
                .team(savedTeam)
                .user(master)
                .joinedAt(LocalDateTime.now())
                .build());

        return TeamMapper.toDto(savedTeam);
    }

    @Transactional(readOnly = true)
    public List<TeamDto> listMyTeams(User user) {
        return teamMemberRepository.findAllByUserId(user.getId()).stream()
                .map(member -> TeamMapper.toDto(member.getTeam()))
                .toList();
    }

    /** Só o master. O nome passa pelas mesmas validações da criação (TeamDto). */
    @Transactional
    public TeamDto renameTeam(Long teamId, String name, User requester) {
        teamAccessService.requireMaster(teamId, requester.getId());

        Team team = findTeam(teamId);
        team.setName(name);
        return TeamMapper.toDto(teamRepository.save(team));
    }

    /**
     * Só o master. O novo master precisa ser outro membro da equipe;
     * o antigo continua como membro comum.
     */
    @Transactional
    public TeamDto transferMaster(Long teamId, Long newMasterId, User requester) {
        teamAccessService.requireMaster(teamId, requester.getId());

        if (requester.getId().equals(newMasterId)) {
            throw new BusinessRuleException("Você já é o master desta equipe.");
        }

        Team team = findTeam(teamId);
        User newMaster = teamMemberRepository.findByTeamIdAndUserId(teamId, newMasterId)
                .map(TeamMember::getUser)
                .orElseThrow(() -> new IllegalArgumentException("O novo master precisa ser membro da equipe."));

        team.setMaster(newMaster);
        Team saved = teamRepository.save(team);

        notify(newMaster.getId(),
                requester.getName() + " transferiu para você o papel de master da equipe " + team.getName() + ".");

        return TeamMapper.toDto(saved);
    }

    /**
     * Só o master. Apaga tudo numa transação, na ordem que respeita as chaves estrangeiras:
     * notificações das tasks → tasks → convites → membros → equipe.
     * Os outros membros são avisados antes (notificação sem task, que sobrevive à exclusão).
     */
    @Transactional
    public void deleteTeam(Long teamId, User requester) {
        teamAccessService.requireMaster(teamId, requester.getId());

        Team team = findTeam(teamId);
        String message = "A equipe " + team.getName() + " foi excluída por " + requester.getName() + ".";

        teamMemberRepository.findAllByTeamId(teamId).stream()
                .map(member -> member.getUser().getId())
                .filter(userId -> !userId.equals(requester.getId()))
                .forEach(userId -> notify(userId, message));

        notificationRepository.deleteAllByTaskTeamId(teamId);
        taskRepository.deleteAllByTeamId(teamId);
        invitationRepository.deleteAllByTeamId(teamId);
        teamMemberRepository.deleteAllByTeamId(teamId);
        teamRepository.deleteById(teamId);

        // Sent after commit, so open boards only react once the team is really gone.
        eventPublisher.publishEvent(BoardEventDto.teamDeleted(teamId, requester.getId()));
    }

    private Team findTeam(Long teamId) {
        return teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Equipe não encontrada."));
    }

    private void notify(Long userId, String message) {
        notificationService.createNotification(
                NotificationDto.builder()
                        .userId(userId)
                        .message(message)
                        .build()
        );
    }
}
