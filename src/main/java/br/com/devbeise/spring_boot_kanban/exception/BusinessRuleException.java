package br.com.devbeise.spring_boot_kanban.exception;

/** Ação válida, mas proibida por uma regra de negócio no estado atual (HTTP 409). */
public class BusinessRuleException extends RuntimeException {

    public BusinessRuleException(String message) {
        super(message);
    }
}
