package br.com.devbeise.spring_boot_kanban.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class CreatePersonalAccessTokenRequestDto {

    @NotBlank(message = "The token name is required.")
    @Size(max = 100, message = "The token name must have at most 100 characters.")
    private String name;
}
