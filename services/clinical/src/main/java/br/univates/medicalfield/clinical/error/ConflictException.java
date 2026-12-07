package br.univates.medicalfield.clinical.error;

/**
 * 409: já existe um registro com este id. Só para o reenvio do mesmo registro, que o client offline
 * trata como concluído; outro registro com dado único repetido é {@link UnprocessableException}.
 * A mensagem vai para o cliente: nada interno nela.
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
