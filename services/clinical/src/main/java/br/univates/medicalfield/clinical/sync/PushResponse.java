package br.univates.medicalfield.clinical.sync;

import java.util.List;

/** Resposta do POST /sync/push: um resultado por item, na ordem do pedido. */
public record PushResponse(List<PushResult> results) {
}
