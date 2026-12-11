package br.com.devbeise.spring_boot_kanban.dto;

import lombok.*;

import java.time.Instant;

/**
 * Response of the creation endpoint: the only time the raw token is ever returned.
 * It is not stored anywhere, so the user must copy it now.
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class CreatedPersonalAccessTokenDto {

    private Long id;

    private String name;

    private String tokenPrefix;

    private Instant createdAt;

    /** The raw token ("kbn_..."). Shown once. */
    private String token;
}
