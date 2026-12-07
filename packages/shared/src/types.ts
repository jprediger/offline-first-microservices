// Tipos do domínio (preenchidos a partir da modelagem do E1).

export type ServiceName = 'auth' | 'clinical' | 'document';

export interface HealthResponse {
  status: 'ok';
  service: ServiceName;
}
