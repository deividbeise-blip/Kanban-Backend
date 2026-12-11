package br.com.devbeise.spring_boot_kanban.controller;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.dto.CreatePersonalAccessTokenRequestDto;
import br.com.devbeise.spring_boot_kanban.dto.CreatedPersonalAccessTokenDto;
import br.com.devbeise.spring_boot_kanban.dto.PersonalAccessTokenDto;
import br.com.devbeise.spring_boot_kanban.service.PersonalAccessTokenService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Personal access tokens of the logged-in user, for the MCP endpoint (/mcp).
 * Authenticated with the normal JWT: a personal access token cannot manage tokens.
 */
@RestController
@RequestMapping("/api/tokens")
@RequiredArgsConstructor
public class PersonalAccessTokenController {

    private final PersonalAccessTokenService tokenService;

    /** 201 with the raw token, shown only in this response. 409 when the user already has 5 active tokens. */
    @PostMapping
    public ResponseEntity<CreatedPersonalAccessTokenDto> create(@RequestBody @Valid CreatePersonalAccessTokenRequestDto dto,
                                                                @AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(tokenService.create(user, dto.getName()));
    }

    /** Active tokens, newest first. Never includes the raw token or its hash. */
    @GetMapping
    public ResponseEntity<List<PersonalAccessTokenDto>> list(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(tokenService.listActive(user));
    }

    /** 204; 404 if the token does not exist or belongs to someone else. Revoking twice is a no-op. */
    @DeleteMapping("/{tokenId}")
    public ResponseEntity<Void> revoke(@PathVariable Long tokenId, @AuthenticationPrincipal User user) {
        tokenService.revoke(user, tokenId);
        return ResponseEntity.noContent().build();
    }
}
