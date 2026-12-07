/**
 * Strategy (GoF) da resolução de conflitos do sync: {@link ConflictResolutionStrategy},
 * com {@link LastWriteWinsStrategy} (padrão) e {@link ServerWinsStrategy}, escolhidas
 * pela propriedade medicalfield.sync.strategy (SYNC_STRATEGY). Quem usa é o SyncService
 * (Context), por meio de PatientSync e MedicalRecordSync.
 */
package br.univates.medicalfield.clinical.sync.strategy;
