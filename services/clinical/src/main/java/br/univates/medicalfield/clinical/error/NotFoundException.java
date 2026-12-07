package br.univates.medicalfield.clinical.error;

/** 404: o recurso da URL não existe. A mensagem vai para o cliente: nada interno nela. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
