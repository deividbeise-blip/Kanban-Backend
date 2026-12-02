package br.com.devbeise.spring_boot_kanban.controller;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.dto.TeamDto;
import br.com.devbeise.spring_boot_kanban.dto.TransferMasterRequestDto;
import br.com.devbeise.spring_boot_kanban.service.TeamMemberService;
import br.com.devbeise.spring_boot_kanban.service.TeamService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/teams")
@RequiredArgsConstructor
public class TeamController {

    private final TeamService teamService;
    private final TeamMemberService teamMemberService;

    @PostMapping
    public ResponseEntity<TeamDto> createTeam(@RequestBody @Valid TeamDto dto,
                                              @AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(teamService.createTeam(dto, user));
    }

    @GetMapping("/mine")
    public ResponseEntity<List<TeamDto>> myTeams(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(teamService.listMyTeams(user));
    }

    /** Só o master. Mesmas validações do nome na criação. */
    @PutMapping("/{teamId}")
    public ResponseEntity<TeamDto> renameTeam(@PathVariable Long teamId,
                                              @RequestBody @Valid TeamDto dto,
                                              @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(teamService.renameTeam(teamId, dto.getName(), user));
    }

    /** Só o master. Apaga tasks, convites, membros e a equipe; avisa os outros membros. */
    @DeleteMapping("/{teamId}")
    public ResponseEntity<Void> deleteTeam(@PathVariable Long teamId,
                                           @AuthenticationPrincipal User user) {
        teamService.deleteTeam(teamId, user);
        return ResponseEntity.noContent().build();
    }

    /** Só o master. 400 se o novo master não for membro; 409 se for ele mesmo. */
    @PostMapping("/{teamId}/transfer-master")
    public ResponseEntity<TeamDto> transferMaster(@PathVariable Long teamId,
                                                  @RequestBody @Valid TransferMasterRequestDto dto,
                                                  @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(teamService.transferMaster(teamId, dto.getUserId(), user));
    }

    /** Só o master; não pode remover a si mesmo (409). As tasks do removido ficam sem responsável. */
    @DeleteMapping("/{teamId}/members/{userId}")
    public ResponseEntity<Void> removeMember(@PathVariable Long teamId,
                                             @PathVariable Long userId,
                                             @AuthenticationPrincipal User user) {
        teamMemberService.removeMember(teamId, userId, user);
        return ResponseEntity.noContent().build();
    }

    /** Qualquer membro, menos o master (409). As tasks de quem sai ficam sem responsável. */
    @PostMapping("/{teamId}/leave")
    public ResponseEntity<Void> leaveTeam(@PathVariable Long teamId,
                                          @AuthenticationPrincipal User user) {
        teamMemberService.leaveTeam(teamId, user);
        return ResponseEntity.noContent().build();
    }
}
