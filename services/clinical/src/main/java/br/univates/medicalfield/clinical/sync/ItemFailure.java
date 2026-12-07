package br.univates.medicalfield.clinical.sync;

/**
 * Um item do push que não pode ser aplicado. Lançada dentro da transação do item,
 * que é desfeita; o SyncService transforma em resposta daquele item só.
 */
final class ItemFailure extends RuntimeException {

    private final PushStatus status;

    private ItemFailure(PushStatus status, String message) {
        super(message, null, false, false);
        this.status = status;
    }

    static ItemFailure rejected(String message) {
        return new ItemFailure(PushStatus.REJECTED, message);
    }

    static ItemFailure missingDependency(String message) {
        return new ItemFailure(PushStatus.MISSING_DEPENDENCY, message);
    }

    PushStatus status() {
        return status;
    }
}
