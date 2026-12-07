package br.com.devbeise.spring_boot_kanban.dto;

import lombok.*;

/** STOMP payload sent to /app/teams/{teamId}/chat. Content is validated by ChatService. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class SendChatMessageRequestDto {

    private String content;
}
