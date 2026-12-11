package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.database.repository.ChatMessageRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.NotificationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.PersonalAccessTokenRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamInvitationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.VerificationTokenRepository;
import br.com.devbeise.spring_boot_kanban.functional.support.CapturingMailSender;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import br.com.devbeise.spring_boot_kanban.service.GoogleIdTokenVerifier;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Every scenario starts from an empty database, an empty inbox and an unstubbed Google verifier.
 * Repositories are used here only to clean up; the steps themselves go through the HTTP API.
 */
public class Hooks {

    @Autowired private NotificationRepository notificationRepository;
    @Autowired private ChatMessageRepository chatMessageRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private TeamInvitationRepository teamInvitationRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private VerificationTokenRepository verificationTokenRepository;
    @Autowired private PersonalAccessTokenRepository personalAccessTokenRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CapturingMailSender mailSender;
    @Autowired private GoogleIdTokenVerifier googleIdTokenVerifier;
    @Autowired private ScenarioState state;

    @Before(order = 0)
    public void startFromCleanState() {
        // Children before parents, following the foreign keys.
        notificationRepository.deleteAllInBatch();
        chatMessageRepository.deleteAllInBatch();
        taskRepository.deleteAllInBatch();
        teamInvitationRepository.deleteAllInBatch();
        teamMemberRepository.deleteAllInBatch();
        teamRepository.deleteAllInBatch();
        verificationTokenRepository.deleteAllInBatch();
        personalAccessTokenRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();

        mailSender.clear();
        Mockito.reset(googleIdTokenVerifier);
    }

    @After
    public void closeWebSocketConnections() {
        state.closeConnections();
    }
}
