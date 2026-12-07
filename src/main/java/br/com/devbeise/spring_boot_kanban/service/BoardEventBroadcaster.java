package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.dto.BoardEventDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends board events to /topic/teams/{teamId}/board only after the publishing transaction commits,
 * so subscribers never see a change that was rolled back. Events published outside a transaction
 * are dropped (every publisher is a @Transactional service method).
 *
 * The send goes to the in-memory broker: no database access and no extra queries.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BoardEventBroadcaster {

    private final SimpMessagingTemplate messagingTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBoardEvent(BoardEventDto event) {
        try {
            messagingTemplate.convertAndSend(topicFor(event.getTeamId()), event);
        } catch (RuntimeException e) {
            // The change is already committed; a broadcast failure must not turn the REST response into an error.
            log.warn("Failed to broadcast board event {} for team {}", event.getType(), event.getTeamId(), e);
        }
    }

    public static String topicFor(Long teamId) {
        return "/topic/teams/" + teamId + "/board";
    }
}
