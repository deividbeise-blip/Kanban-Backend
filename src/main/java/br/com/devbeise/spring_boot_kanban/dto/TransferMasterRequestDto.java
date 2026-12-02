package br.com.devbeise.spring_boot_kanban.dto;

import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class TransferMasterRequestDto {

    @NotNull(message = "Informe o usuário que será o novo master.")
    private Long userId;
}
