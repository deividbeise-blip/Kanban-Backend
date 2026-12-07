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
import br.com.devbeise.spring_boot_kanban.dto.BoardEventType;
import br.com.devbeise.spring_boot_kanban.dto.NotificationDto;
import br.com.devbeise.spring_boot_kanban.dto.TeamDto;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamServiceTest {

    private static final Long TEAM_ID = 10L;

    @Mock private TeamRepository teamRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private TeamInvitationRepository invitationRepository;
    @Mock private TaskRepository taskRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private TeamAccessService teamAccessService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks private TeamService teamService;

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
    void renameUpdatesNameWhenMaster() {
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(teamRepository.save(team)).thenReturn(team);

        TeamDto dto = teamService.renameTeam(TEAM_ID, "Time B", master);

        assertEquals("Time B", dto.getName());
        verify(teamAccessService).requireMaster(TEAM_ID, master.getId());
    }

    @Test
    void renameFailsForNonMaster() {
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMaster(TEAM_ID, member.getId());

        assertThrows(AccessDeniedBusinessException.class, () -> teamService.renameTeam(TEAM_ID, "Outro", member));
        verify(teamRepository, never()).save(any());
    }

    @Test
    void transferToSelfFails() {
        assertThrows(BusinessRuleException.class, () -> teamService.transferMaster(TEAM_ID, master.getId(), master));
        verify(teamRepository, never()).save(any());
    }

    @Test
    void transferToNonMemberFails() {
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(teamMemberRepository.findByTeamIdAndUserId(TEAM_ID, 99L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> teamService.transferMaster(TEAM_ID, 99L, master));
        verify(teamRepository, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test
    void transferMakesMemberMasterAndNotifiesHim() {
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(teamMemberRepository.findByTeamIdAndUserId(TEAM_ID, member.getId()))
                .thenReturn(Optional.of(TeamMember.builder().team(team).user(member).build()));
        when(teamRepository.save(team)).thenReturn(team);

        TeamDto dto = teamService.transferMaster(TEAM_ID, member.getId(), master);

        assertEquals(member.getId(), dto.getMasterId());
        // o antigo master continua como membro: nenhuma linha de team_members é apagada
        verify(teamMemberRepository, never()).deleteByTeamIdAndUserId(any(), any());
        ArgumentCaptor<NotificationDto> captor = ArgumentCaptor.forClass(NotificationDto.class);
        verify(notificationService).createNotification(captor.capture());
        assertEquals(member.getId(), captor.getValue().getUserId());
    }

    @Test
    void deleteNotifiesOthersThenDeletesInForeignKeyOrder() {
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(teamMemberRepository.findAllByTeamId(TEAM_ID)).thenReturn(List.of(
                TeamMember.builder().team(team).user(master).build(),
                TeamMember.builder().team(team).user(member).build()));

        teamService.deleteTeam(TEAM_ID, master);

        InOrder order = inOrder(notificationService, notificationRepository, taskRepository,
                invitationRepository, teamMemberRepository, teamRepository);
        ArgumentCaptor<NotificationDto> captor = ArgumentCaptor.forClass(NotificationDto.class);
        order.verify(notificationService).createNotification(captor.capture());
        order.verify(notificationRepository).deleteAllByTaskTeamId(TEAM_ID);
        order.verify(taskRepository).deleteAllByTeamId(TEAM_ID);
        order.verify(invitationRepository).deleteAllByTeamId(TEAM_ID);
        order.verify(teamMemberRepository).deleteAllByTeamId(TEAM_ID);
        order.verify(teamRepository).deleteById(TEAM_ID);

        // só o outro membro é avisado, e a notificação não aponta para task (sobrevive à exclusão)
        assertEquals(member.getId(), captor.getValue().getUserId());
        assertEquals(null, captor.getValue().getTaskId());
        assertTrue(captor.getValue().getMessage().contains("Time A"));
    }

    @Test
    void deletePublishesTeamDeletedAfterRemovingData() {
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));

        teamService.deleteTeam(TEAM_ID, master);

        InOrder order = inOrder(teamRepository, eventPublisher);
        order.verify(teamRepository).deleteById(TEAM_ID);
        ArgumentCaptor<BoardEventDto> captor = ArgumentCaptor.forClass(BoardEventDto.class);
        order.verify(eventPublisher).publishEvent(captor.capture());
        BoardEventDto event = captor.getValue();
        assertEquals(BoardEventType.TEAM_DELETED, event.getType());
        assertEquals(TEAM_ID, event.getTeamId());
        assertEquals(master.getId(), event.getActorId());
        assertNull(event.getTaskId());
        assertNull(event.getTask());
        assertNotNull(event.getTimestamp());
    }

    @Test
    void deleteFailsForNonMasterWithoutTouchingData() {
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMaster(TEAM_ID, member.getId());

        assertThrows(AccessDeniedBusinessException.class, () -> teamService.deleteTeam(TEAM_ID, member));
        verifyNoInteractions(notificationRepository, taskRepository, invitationRepository, notificationService,
                eventPublisher);
        verify(teamRepository, never()).deleteById(any());
    }
}
