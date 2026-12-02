package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.dto.NotificationDto;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamMemberServiceTest {

    private static final Long TEAM_ID = 10L;

    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private TaskRepository taskRepository;
    @Mock private TeamAccessService teamAccessService;
    @Mock private NotificationService notificationService;

    @InjectMocks private TeamMemberService teamMemberService;

    private User master;
    private User member;
    private Team team;

    @BeforeEach
    void setUp() {
        master = User.builder().id(1L).name("Ana").email("ana@example.com").build();
        member = User.builder().id(2L).name("Bruno").email("bruno@example.com").build();
        team = Team.builder().id(TEAM_ID).name("Time A").master(master).build();
    }

    @Test
    void masterCannotLeave() {
        when(teamRepository.existsByIdAndMasterId(TEAM_ID, master.getId())).thenReturn(true);

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> teamMemberService.leaveTeam(TEAM_ID, master));

        assertEquals("Transfira o papel de master antes de sair da equipe.", ex.getMessage());
        verifyNoInteractions(taskRepository);
        verify(teamMemberRepository, never()).deleteByTeamIdAndUserId(any(), any());
    }

    @Test
    void leaveUnassignsTasksAndRemovesMembership() {
        when(teamRepository.existsByIdAndMasterId(TEAM_ID, member.getId())).thenReturn(false);

        teamMemberService.leaveTeam(TEAM_ID, member);

        verify(teamAccessService).requireMember(TEAM_ID, member.getId());
        verify(taskRepository).unassignUserInTeam(TEAM_ID, member.getId());
        verify(teamMemberRepository).deleteByTeamIdAndUserId(TEAM_ID, member.getId());
    }

    @Test
    void nonMemberCannotLeave() {
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMember(TEAM_ID, 99L);
        User outsider = User.builder().id(99L).name("Zé").build();

        assertThrows(AccessDeniedBusinessException.class, () -> teamMemberService.leaveTeam(TEAM_ID, outsider));
        verifyNoInteractions(taskRepository);
    }

    @Test
    void masterCannotRemoveHimself() {
        assertThrows(BusinessRuleException.class,
                () -> teamMemberService.removeMember(TEAM_ID, master.getId(), master));
        verifyNoInteractions(taskRepository, notificationService);
    }

    @Test
    void removeNonMemberReturnsNotFound() {
        when(teamMemberRepository.findByTeamIdAndUserId(TEAM_ID, 99L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> teamMemberService.removeMember(TEAM_ID, 99L, master));
        verifyNoInteractions(taskRepository, notificationService);
    }

    @Test
    void onlyMasterCanRemove() {
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMaster(TEAM_ID, member.getId());

        assertThrows(AccessDeniedBusinessException.class,
                () -> teamMemberService.removeMember(TEAM_ID, master.getId(), member));
        verifyNoInteractions(taskRepository, notificationService);
    }

    @Test
    void removeUnassignsTasksDeletesMembershipAndNotifiesRemoved() {
        when(teamMemberRepository.findByTeamIdAndUserId(TEAM_ID, member.getId()))
                .thenReturn(Optional.of(TeamMember.builder().team(team).user(member).build()));

        teamMemberService.removeMember(TEAM_ID, member.getId(), master);

        verify(taskRepository).unassignUserInTeam(TEAM_ID, member.getId());
        verify(teamMemberRepository).deleteByTeamIdAndUserId(TEAM_ID, member.getId());
        ArgumentCaptor<NotificationDto> captor = ArgumentCaptor.forClass(NotificationDto.class);
        verify(notificationService).createNotification(captor.capture());
        assertEquals(member.getId(), captor.getValue().getUserId());
        assertEquals("Você foi removido da equipe Time A.", captor.getValue().getMessage());
    }
}
