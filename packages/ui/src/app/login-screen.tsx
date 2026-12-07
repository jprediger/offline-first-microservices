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

// Login dos dois apps: logo e card centralizados na tela.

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
    <main className="relative flex min-h-svh flex-col items-center justify-center gap-6 bg-muted/40 p-6 md:p-10">
      <div className="absolute top-4 right-4">
        <ThemeToggle />
      </div>
      <Brand appName={appName} appSubtitle={appSubtitle} />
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
  );
}

function Brand({ appName, appSubtitle }: { appName: string; appSubtitle: string }) {
  return (
    <div className="flex flex-col items-center gap-3 text-center">
      <div className="flex size-12 items-center justify-center rounded-xl bg-primary text-primary-foreground shadow-sm">
        <ActivityIcon className="size-6" />
      </div>
      <div className="leading-tight">
        <p className="text-xl font-semibold">{appName}</p>
        <p className="text-sm text-muted-foreground">{appSubtitle}</p>
      </div>
    </div>
  );
}
