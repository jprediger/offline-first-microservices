import type { ComponentType, ReactNode } from 'react';
import { CloudAlertIcon, InboxIcon } from 'lucide-react';
import type { TriageColor, TriageProtocol } from '@medicalfield/shared';
import { Badge } from '@medicalfield/ui/components/badge';
import { Card, CardContent } from '@medicalfield/ui/components/card';
import { Empty, EmptyDescription, EmptyHeader, EmptyMedia } from '@medicalfield/ui/components/empty';
import { Skeleton } from '@medicalfield/ui/components/skeleton';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@medicalfield/ui/components/table';
import { PROTOCOL_LABEL, TRIAGE_LABEL } from '@medicalfield/ui/lib/labels';
import { cn } from '@medicalfield/ui/lib/utils';

// Blocos de exibição das telas: cabeçalho da tela, tabela, indicadores e a cor da triagem.

export function PageHeader({ title, description, actions }: { title: string; description?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-3">
      <div className="min-w-0 space-y-1">
        <h1 className="text-xl font-semibold tracking-tight md:text-2xl">{title}</h1>
        {description && <p className="text-sm text-muted-foreground">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

export interface Column<T> {
  header: string;
  cell: (row: T) => ReactNode;
  className?: string;
}

interface DataTableProps<T> {
  /** `null` enquanto carrega. */
  rows: T[] | null;
  columns: Column<T>[];
  empty: string;
  rowKey?: (row: T, index: number) => string | number;
  /** A carga falhou e não há dados: mostra o aviso no lugar do "carregando" (o erro em si fica na tela). */
  failed?: boolean;
}

const LOADING_ROWS = 5;

function EmptyCard({ icon: Icon, children }: { icon: ComponentType; children: ReactNode }) {
  return (
    <Card>
      <Empty>
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <Icon />
          </EmptyMedia>
          <EmptyDescription>{children}</EmptyDescription>
        </EmptyHeader>
      </Empty>
    </Card>
  );
}

export function DataTable<T>({ rows, columns, empty, rowKey = (_, i) => i, failed = false }: DataTableProps<T>) {
  if (rows === null && failed) return <EmptyCard icon={CloudAlertIcon}>Não foi possível carregar os dados.</EmptyCard>;
  if (rows !== null && rows.length === 0) return <EmptyCard icon={InboxIcon}>{empty}</EmptyCard>;

  return (
    <Card className="overflow-hidden py-0">
      <Table>
        <TableHeader className="bg-muted/50">
          <TableRow>
            {columns.map((c) => (
              <TableHead key={c.header} className={cn('h-10 text-xs font-medium tracking-wide text-muted-foreground uppercase', c.className)}>
                {c.header}
              </TableHead>
            ))}
          </TableRow>
        </TableHeader>
        <TableBody>
          {rows === null
            ? Array.from({ length: LOADING_ROWS }, (_, i) => (
                <TableRow key={i} className="hover:bg-transparent">
                  {columns.map((c) => (
                    <TableCell key={c.header}>
                      <Skeleton className="h-4 w-full max-w-40" />
                    </TableCell>
                  ))}
                </TableRow>
              ))
            : rows.map((row, i) => (
                <TableRow key={rowKey(row, i)}>
                  {columns.map((c) => (
                    <TableCell key={c.header} className={cn('align-top whitespace-normal', c.className)}>
                      {c.cell(row)}
                    </TableCell>
                  ))}
                </TableRow>
              ))}
        </TableBody>
      </Table>
      {rows === null && (
        <span role="status" className="sr-only">
          Carregando...
        </span>
      )}
    </Card>
  );
}

/** Fundo e texto de cada cor de triagem (badge e seletor de cor). */
export const TRIAGE_COLOR_CLASS: Record<TriageColor, string> = {
  red: 'bg-red-600 text-white',
  orange: 'bg-orange-500 text-white',
  yellow: 'bg-yellow-400 text-yellow-950',
  green: 'bg-green-600 text-white',
  blue: 'bg-blue-600 text-white',
  black: 'bg-neutral-900 text-white dark:bg-neutral-100 dark:text-neutral-900',
};

export function TriageBadge({ color, protocol }: { color: TriageColor; protocol?: TriageProtocol }) {
  const label = TRIAGE_LABEL[color] ?? color;
  return (
    <Badge className={cn('border-transparent', TRIAGE_COLOR_CLASS[color])}>
      {protocol ? `${PROTOCOL_LABEL[protocol] ?? protocol} · ${label}` : label}
    </Badge>
  );
}

const TONE: Record<'default' | 'success' | 'warning' | 'destructive', string> = {
  default: 'bg-primary/10 text-primary',
  success: 'bg-success/15 text-success',
  warning: 'bg-warning/20 text-warning-foreground dark:text-warning',
  destructive: 'bg-destructive/10 text-destructive',
};

export function StatCard({
  label,
  value,
  hint,
  icon: Icon,
  tone = 'default',
}: {
  label: string;
  value: ReactNode;
  hint?: ReactNode;
  icon?: ComponentType<{ className?: string }>;
  tone?: keyof typeof TONE;
}) {
  return (
    <Card className="gap-0 py-4">
      <CardContent className="flex items-start justify-between gap-3 px-4">
        <div className="min-w-0 space-y-1">
          <p className="text-sm text-muted-foreground">{label}</p>
          <p className="text-2xl font-semibold tabular-nums">{value}</p>
          {hint && <p className="truncate text-xs text-muted-foreground">{hint}</p>}
        </div>
        {Icon && (
          <div className={cn('flex size-9 shrink-0 items-center justify-center rounded-lg', TONE[tone])}>
            <Icon className="size-4" />
          </div>
        )}
      </CardContent>
    </Card>
  );
}
