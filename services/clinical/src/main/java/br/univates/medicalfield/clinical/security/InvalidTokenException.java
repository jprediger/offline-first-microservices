package br.univates.medicalfield.clinical.security;

/** Token ausente, malformado, com assinatura errada, de outro emissor ou vencido. */
public class InvalidTokenException extends RuntimeException {

    public InvalidTokenException(String message, Throwable cause) {
        super(message, cause);
    }
}
