import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ConnectivityMonitor } from '../src/sync/connectivity.ts';

function setNavigatorOnline(value: boolean) {
  Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => value });
  window.dispatchEvent(new Event(value ? 'online' : 'offline'));
}

beforeEach(() => {
  localStorage.clear();
  setNavigatorOnline(true);
});

describe('ConnectivityMonitor (Observer)', () => {
  it('online só com a rede real e a chave de simulação ligadas', () => {
    const monitor = new ConnectivityMonitor();
    expect(monitor.state).toBe('online');
    monitor.setSimulatedOnline(false);
    expect(monitor.state).toBe('offline');
    monitor.setSimulatedOnline(true);
    setNavigatorOnline(false);
    expect(monitor.state).toBe('offline');
  });

  it('avisa os inscritos só quando o estado muda', () => {
    const monitor = new ConnectivityMonitor();
    const listener = vi.fn();
    monitor.subscribe(listener);

    monitor.setSimulatedOnline(true); // já estava online: sem aviso
    monitor.setSimulatedOnline(false);
    setNavigatorOnline(false); // continua offline: sem aviso
    setNavigatorOnline(true);
    monitor.setSimulatedOnline(true);

    expect(listener.mock.calls.map((c) => c[0])).toEqual(['offline', 'online']);
  });

  it('cancelar a inscrição para de avisar', () => {
    const monitor = new ConnectivityMonitor();
    const listener = vi.fn();
    const unsubscribe = monitor.subscribe(listener);
    unsubscribe();
    monitor.setSimulatedOnline(false);
    expect(listener).not.toHaveBeenCalled();
  });

  it('a chave de simulação é persistida (recarregar a página mantém o modo)', () => {
    new ConnectivityMonitor().setSimulatedOnline(false);
    const reloaded = new ConnectivityMonitor();
    expect(reloaded.simulatedOnline).toBe(false);
    expect(reloaded.state).toBe('offline');
  });
});
