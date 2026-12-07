package br.com.devbeise.spring_boot_kanban.dto;

import lombok.*;

import java.util.List;

/**
 * One page of chat history. Messages are in chronological order (oldest first).
 * To load older messages, call the endpoint again with before=nextCursor.
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ChatMessagePageDto {

    private List<ChatMessageDto> messages;
    /** Id of the oldest message in this page, or null when there is nothing older. */
    private Long nextCursor;
    private boolean hasMore;
}
