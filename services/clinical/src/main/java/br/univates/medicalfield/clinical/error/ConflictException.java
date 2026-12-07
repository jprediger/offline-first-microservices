package br.univates.medicalfield.clinical.error;

/** 409: o recurso já existe (id repetido, prontuário duplicado...). A mensagem vai para o cliente: nada interno nela. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
