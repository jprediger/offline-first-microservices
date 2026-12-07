import { useEffect, useState } from 'react';
import { SERVICES, getHealth, type ServiceName } from '@medicalfield/shared';

// E9: login, telas de pessoa/prontuário/atendimento, chave "Simular conectividade" e fila de sync.
export function App() {
  const [online, setOnline] = useState<Partial<Record<ServiceName, boolean>>>({});

  useEffect(() => {
    for (const s of SERVICES) {
      getHealth(s)
        .then(() => setOnline((prev) => ({ ...prev, [s]: true })))
        .catch(() => setOnline((prev) => ({ ...prev, [s]: false })));
    }
  }, []);

  return (
    <main style={{ fontFamily: 'system-ui, sans-serif', padding: '1rem' }}>
      <h1>MedicalField · Socorrista</h1>
      <ul>
        {SERVICES.map((s) => (
          <li key={s}>
            {s}: <strong>{online[s] === undefined ? '...' : online[s] ? 'online' : 'inacessível'}</strong>
          </li>
        ))}
      </ul>
    </main>
  );
}
