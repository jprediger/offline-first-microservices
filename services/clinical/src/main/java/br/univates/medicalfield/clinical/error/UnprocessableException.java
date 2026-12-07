package br.univates.medicalfield.clinical.error;

/**
 * 422: a requisição é válida, mas aponta para algo que não existe (pessoa, medicamento...) ou repete
 * um dado único de outro registro (cpf, cns, prontuário da pessoa). A mensagem vai para o cliente: nada interno nela.
 */
public class UnprocessableException extends RuntimeException {

    public UnprocessableException(String message) {
        super(message);
    }
}
