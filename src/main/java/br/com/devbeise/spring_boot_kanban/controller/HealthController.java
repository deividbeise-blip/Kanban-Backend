package br.com.devbeise.spring_boot_kanban.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ping público para o monitor de uptime manter a instância acordada.
 * Não acessa o banco de propósito: o Neon free desliga quando ocioso e tem cota de horas.
 */
@RestController
public class HealthController {

    @GetMapping("/ping")
    public ResponseEntity<String> ping() {
        return ResponseEntity.ok("pong");
    }
}
