import { useState, type FormEvent, type ReactNode } from 'react';
import { ActivityIcon, AlertCircleIcon, InfoIcon } from 'lucide-react';
import { HttpError, login, type Session } from '@medicalfield/shared';
import { Alert, AlertDescription } from '@medicalfield/ui/components/alert';
import { Button } from '@medicalfield/ui/components/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@medicalfield/ui/components/card';
import { Field, FieldGroup, FieldLabel } from '@medicalfield/ui/components/field';
import { Input } from '@medicalfield/ui/components/input';
import { Spinner } from '@medicalfield/ui/components/spinner';
import { ThemeToggle } from './theme-toggle.tsx';

// Login dos dois apps: painel da marca à esquerda (some no celular) e o formulário à direita.

interface LoginScreenProps {
  appName: string;
  appSubtitle: string;
  onLogin: (session: Session) => void;
  /** Se presente, o login fica bloqueado e o motivo aparece (ex.: client offline). */
  blockedReason?: string;
  /** Aviso acima do formulário (ex.: sessão expirada). */
  notice?: ReactNode;
  /** Conteúdo extra abaixo do formulário (ex.: chave de conectividade do client). */
  children?: ReactNode;
}

export function loginErrorMessage(err: unknown): string {
  if (!(err instanceof HttpError)) return 'Sem conexão com o servidor.';
  return err.status === 401 ? 'Registro ou senha inválidos.' : err.message;
}

export function LoginScreen({ appName, appSubtitle, onLogin, blockedReason, notice, children }: LoginScreenProps) {
  const [registration, setRegistration] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    setBusy(true);
    try {
      onLogin(await login(registration.trim(), password));
    } catch (err) {
      setError(loginErrorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="grid min-h-svh lg:grid-cols-2">
      <aside className="relative hidden flex-col justify-between overflow-hidden bg-primary p-10 text-primary-foreground lg:flex">
        <div className="pointer-events-none absolute -top-24 -right-24 size-96 rounded-full bg-white/10 blur-3xl" />
        <div className="pointer-events-none absolute -bottom-32 -left-16 size-96 rounded-full bg-black/10 blur-3xl" />
        <Brand appName={appName} appSubtitle={appSubtitle} inverted />
        <blockquote className="relative max-w-md space-y-2">
          <p className="text-2xl leading-snug font-medium">Prontuário de emergência que funciona onde o sinal não chega.</p>
          <footer className="text-sm text-primary-foreground/70">Atendimento pré-hospitalar com sincronização offline-first.</footer>
        </blockquote>
      </aside>

      <main className="relative flex flex-col items-center justify-center gap-6 p-6 md:p-10">
        <div className="absolute top-4 right-4">
          <ThemeToggle />
        </div>
        <div className="lg:hidden">
          <Brand appName={appName} appSubtitle={appSubtitle} />
        </div>
        <Card className="w-full max-w-sm">
          <CardHeader>
            <CardTitle className="text-lg">Entrar</CardTitle>
            <CardDescription>Use o seu registro profissional e a senha.</CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={submit}>
              <FieldGroup>
                {notice && (
                  <Alert>
                    <InfoIcon />
                    <AlertDescription>{notice}</AlertDescription>
                  </Alert>
                )}
                <Field>
                  <FieldLabel htmlFor="registration">Registro (CRM, COREN ou socorrista)</FieldLabel>
                  <Input
                    id="registration"
                    autoComplete="username"
                    placeholder="ex.: RES0001"
                    value={registration}
                    onChange={(e) => setRegistration(e.target.value)}
                    required
                  />
                </Field>
                <Field>
                  <FieldLabel htmlFor="password">Senha</FieldLabel>
                  <Input
                    id="password"
                    type="password"
                    autoComplete="current-password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    required
                  />
                </Field>
                {blockedReason && (
                  <Alert>
                    <InfoIcon />
                    <AlertDescription>{blockedReason}</AlertDescription>
                  </Alert>
                )}
                {error && (
                  <Alert variant="destructive">
                    <AlertCircleIcon />
                    <AlertDescription>{error}</AlertDescription>
                  </Alert>
                )}
                <Button type="submit" size="lg" className="w-full" disabled={Boolean(blockedReason) || busy}>
                  {busy && <Spinner aria-hidden />}
                  Entrar
                </Button>
              </FieldGroup>
            </form>
          </CardContent>
        </Card>
        {children && <div className="w-full max-w-sm">{children}</div>}
      </main>
    </div>
  );
}

function Brand({ appName, appSubtitle, inverted = false }: { appName: string; appSubtitle: string; inverted?: boolean }) {
  return (
    <div className="relative flex items-center gap-3">
      <div
        className={
          inverted
            ? 'flex size-10 items-center justify-center rounded-xl bg-white/15 ring-1 ring-white/25'
            : 'flex size-10 items-center justify-center rounded-xl bg-primary text-primary-foreground'
        }
      >
        <ActivityIcon className="size-5" />
      </div>
      <div className="leading-tight">
        <p className="text-lg font-semibold">{appName}</p>
        <p className={inverted ? 'text-sm text-primary-foreground/70' : 'text-sm text-muted-foreground'}>{appSubtitle}</p>
      </div>
    </div>
  );
}
