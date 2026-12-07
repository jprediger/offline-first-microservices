import { MoonIcon, SunIcon } from 'lucide-react';
import { Button } from '@medicalfield/ui/components/button';
import { useTheme } from '@medicalfield/ui/components/theme-provider';

/** Alterna entre claro e escuro (a partir do tema em uso, mesmo que venha do sistema). */
export function ThemeToggle() {
  const { resolvedTheme, setTheme } = useTheme();
  const next = resolvedTheme === 'dark' ? 'light' : 'dark';
  const label = next === 'dark' ? 'Usar tema escuro' : 'Usar tema claro';
  return (
    <Button variant="ghost" size="icon" aria-label={label} title={label} onClick={() => setTheme(next)}>
      {next === 'dark' ? <MoonIcon /> : <SunIcon />}
    </Button>
  );
}
