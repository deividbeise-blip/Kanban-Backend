package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.InvitationStatus;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamInvitation;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamInvitationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamInvitationServiceTest {

    private static final Long TEAM_ID = 10L;
    private static final Long INVITATION_ID = 7L;

    @Mock private TeamInvitationRepository invitationRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private UserRepository userRepository;
    @Mock private TeamAccessService teamAccessService;
    @Mock private NotificationService notificationService;

    @InjectMocks private TeamInvitationService invitationService;

    private User master;
    private User invited;
    private TeamInvitation invitation;

    @BeforeEach
    void setUp() {
        master = User.builder().id(1L).name("Ana").build();
        invited = User.builder().id(3L).name("Caio").build();
        Team team = Team.builder().id(TEAM_ID).name("Time A").master(master).build();
        invitation = TeamInvitation.builder().id(INVITATION_ID).team(team).invitedUser(invited).invitedBy(master).build();
    }

    @Test
    void cancelMarksPendingInvitationAsCanceled() {
        when(invitationRepository.findByIdAndTeamId(INVITATION_ID, TEAM_ID)).thenReturn(Optional.of(invitation));

        invitationService.cancel(TEAM_ID, INVITATION_ID, master);

        assertEquals(InvitationStatus.CANCELED, invitation.getStatus());
        verify(invitationRepository).save(invitation);
        verify(invitationRepository, never()).delete(any());
    }

    @Test
    void cancelOnlyAcceptsPendingInvitations() {
        invitation.setStatus(InvitationStatus.ACCEPTED);
        when(invitationRepository.findByIdAndTeamId(INVITATION_ID, TEAM_ID)).thenReturn(Optional.of(invitation));

        assertThrows(BusinessRuleException.class, () -> invitationService.cancel(TEAM_ID, INVITATION_ID, master));
        assertEquals(InvitationStatus.ACCEPTED, invitation.getStatus());
        verify(invitationRepository, never()).save(any());
    }

    @Test
    void cancelInvitationFromAnotherTeamReturnsNotFound() {
        when(invitationRepository.findByIdAndTeamId(INVITATION_ID, TEAM_ID)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> invitationService.cancel(TEAM_ID, INVITATION_ID, master));
    }

    @Test
    void onlyMasterCanCancel() {
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMaster(TEAM_ID, invited.getId());

        assertThrows(AccessDeniedBusinessException.class,
                () -> invitationService.cancel(TEAM_ID, INVITATION_ID, invited));
        verify(invitationRepository, never()).save(any());
    }

    @Test
    void canceledInvitationCannotBeAccepted() {
        invitation.setStatus(InvitationStatus.CANCELED);
        when(invitationRepository.findByIdAndInvitedUserId(INVITATION_ID, invited.getId()))
                .thenReturn(Optional.of(invitation));

        assertThrows(BusinessRuleException.class, () -> invitationService.accept(INVITATION_ID, invited));
        verify(teamMemberRepository, never()).save(any());
    }
}
