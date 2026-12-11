package br.com.devbeise.spring_boot_kanban.dto;

import lombok.*;

import java.time.Instant;

/** A token as listed to its owner: never the raw value nor its hash. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PersonalAccessTokenDto {

    private Long id;

    private String name;

    /** First characters of the raw token (e.g. "kbn_Ab12Cd34"), to tell tokens apart. */
    private String tokenPrefix;

    private Instant createdAt;

    private Instant lastUsedAt;
}
