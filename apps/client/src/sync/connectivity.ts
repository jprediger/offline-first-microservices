// Observer: guarda o estado da conexão e avisa os inscritos só quando ele muda.
// Inscritos: o indicador na tela e o SyncEngine (sincroniza na volta para online).
// online = chave "Simular conectividade" ligada E rede real (navigator.onLine).

export type Connectivity = 'online' | 'offline';
type Listener = (state: Connectivity) => void;

const KEY = 'medicalfield.simulatedOnline';

export class ConnectivityMonitor {
  private listeners = new Set<Listener>();
  private simulated = localStorage.getItem(KEY) !== 'false'; // persistida: recarregar mantém o modo
  private current: Connectivity = this.compute();

  constructor() {
    window.addEventListener('online', () => this.update());
    window.addEventListener('offline', () => this.update());
  }

  get state(): Connectivity {
    return this.current;
  }

  get simulatedOnline(): boolean {
    return this.simulated;
  }

  setSimulatedOnline(on: boolean): void {
    this.simulated = on;
    localStorage.setItem(KEY, String(on));
    this.update();
  }

  /** Inscreve um ouvinte; devolve a função que cancela a inscrição. */
  subscribe(listener: Listener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  private compute(): Connectivity {
    return this.simulated && navigator.onLine ? 'online' : 'offline';
  }

  private update(): void {
    const next = this.compute();
    if (next === this.current) return;
    this.current = next;
    for (const listener of this.listeners) listener(next);
  }
}
