package br.univates.medicalfield.clinical.error;

import java.util.List;

/** 400 Bad Request: requisição com campos inválidos. */
public class ValidationException extends RuntimeException {

    private final List<String> details;

    public ValidationException(List<String> details) {
        super("invalid request: " + details);
        this.details = List.copyOf(details);
    }

    public List<String> details() {
        return details;
    }
}
