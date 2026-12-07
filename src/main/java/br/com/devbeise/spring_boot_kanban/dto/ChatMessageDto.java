package br.com.devbeise.spring_boot_kanban.dto;

import lombok.*;

import java.time.Instant;

/** A chat message as broadcast over WebSocket and returned by the history endpoint. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ChatMessageDto {

    private Long id;
    private Long teamId;
    private Long senderId;
    private String senderName;
    private String content;
    private Instant createdAt;
}
