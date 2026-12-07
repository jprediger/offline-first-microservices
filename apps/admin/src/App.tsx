import { useEffect, useState } from 'react';
import { SERVICES, getHealth, type ServiceName } from '@medicalfield/shared';

type Status = 'checking' | 'up' | 'down';

// Textos exibidos na UI (em português).
const STATUS_LABEL: Record<Status, string> = {
  checking: 'verificando',
  up: 'ok',
  down: 'fora do ar',
};

// Rotas de UI do portal devem ficar sob /dashboard/... para não colidir com as rotas da API no gateway.
export function App() {
  const [status, setStatus] = useState<Record<ServiceName, Status>>({
    auth: 'checking',
    clinical: 'checking',
    document: 'checking',
  });

  useEffect(() => {
    for (const s of SERVICES) {
      getHealth(s)
        .then(() => setStatus((prev) => ({ ...prev, [s]: 'up' })))
        .catch(() => setStatus((prev) => ({ ...prev, [s]: 'down' })));
    }
  }, []);

  return (
    <main style={{ fontFamily: 'system-ui, sans-serif', padding: '2rem' }}>
      <h1>MedicalField · Portal</h1>
      <ul>
        {SERVICES.map((s) => (
          <li key={s}>
            {s}: <strong>{STATUS_LABEL[status[s]]}</strong>
          </li>
        ))}
      </ul>
    </main>
  );
}
