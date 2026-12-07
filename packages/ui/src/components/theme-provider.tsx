import * as React from 'react';

// Tema claro, escuro ou do sistema. A escolha fica no localStorage e vira a classe
// `light`/`dark` no <html> (o globals.css usa `.dark` para trocar as variáveis).

export type Theme = 'light' | 'dark' | 'system';
type Resolved = 'light' | 'dark';

const KEY = 'medicalfield.theme';
const DARK_QUERY = '(prefers-color-scheme: dark)';

interface ThemeState {
  theme: Theme;
  resolvedTheme: Resolved;
  setTheme: (theme: Theme) => void;
}

// Sem provider (ex.: um teste que monta só um componente) o tema é claro e fixo.
const ThemeContext = React.createContext<ThemeState>({ theme: 'system', resolvedTheme: 'light', setTheme: () => undefined });

const systemTheme = (): Resolved => (window.matchMedia(DARK_QUERY).matches ? 'dark' : 'light');

function storedTheme(): Theme {
  const value = localStorage.getItem(KEY);
  return value === 'light' || value === 'dark' || value === 'system' ? value : 'system';
}

export function ThemeProvider({ children }: { children: React.ReactNode }) {
  const [theme, setThemeState] = React.useState<Theme>(storedTheme);
  const [system, setSystem] = React.useState<Resolved>(systemTheme);
  const resolvedTheme = theme === 'system' ? system : theme;

  React.useEffect(() => {
    const query = window.matchMedia(DARK_QUERY);
    const onChange = () => setSystem(systemTheme());
    query.addEventListener('change', onChange);
    return () => query.removeEventListener('change', onChange);
  }, []);

  React.useEffect(() => {
    const root = document.documentElement;
    root.classList.remove('light', 'dark');
    root.classList.add(resolvedTheme);
  }, [resolvedTheme]);

  const value = React.useMemo<ThemeState>(
    () => ({
      theme,
      resolvedTheme,
      setTheme: (next) => {
        localStorage.setItem(KEY, next);
        setThemeState(next);
      },
    }),
    [theme, resolvedTheme],
  );

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export const useTheme = () => React.useContext(ThemeContext);
