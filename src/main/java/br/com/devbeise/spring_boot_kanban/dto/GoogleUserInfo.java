package br.com.devbeise.spring_boot_kanban.dto;

/**
 * Identity data extracted from a Google ID token whose signature, issuer,
 * audience and expiration have already been verified.
 */
public record GoogleUserInfo(String email, String name, boolean emailVerified) {
}
