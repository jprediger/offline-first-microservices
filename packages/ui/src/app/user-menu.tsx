import { ChevronsUpDownIcon, LogOutIcon } from 'lucide-react';
import type { Role } from '@medicalfield/shared';
import { Avatar, AvatarFallback } from '@medicalfield/ui/components/avatar';
import { Button } from '@medicalfield/ui/components/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@medicalfield/ui/components/dropdown-menu';
import { ROLE_LABEL } from '@medicalfield/ui/lib/labels';

export interface ShellUser {
  name: string;
  registration: string;
  role: Role;
}

/** Iniciais do primeiro e do último nome ("Bruno Lima" → "BL"). */
export function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return '?';
  const first = parts[0][0];
  const last = parts.length > 1 ? parts[parts.length - 1][0] : '';
  return (first + last).toUpperCase();
}

export function UserMenu({ user, onLogout }: { user: ShellUser; onLogout: () => void }) {
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" className="h-9 gap-2 px-1.5" aria-label={`${user.name}: menu do usuário`}>
          <Avatar className="size-7">
            <AvatarFallback className="bg-primary/10 text-xs font-semibold text-primary">{initials(user.name)}</AvatarFallback>
          </Avatar>
          <span className="hidden max-w-40 truncate text-sm font-medium md:inline">{user.name}</span>
          <ChevronsUpDownIcon className="hidden text-muted-foreground md:inline" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-60">
        <DropdownMenuLabel className="flex flex-col gap-0.5 font-normal">
          <span className="truncate font-medium text-foreground">{user.name}</span>
          <span className="text-xs text-muted-foreground">
            {user.registration} · {ROLE_LABEL[user.role] ?? user.role}
          </span>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        <DropdownMenuItem onSelect={onLogout}>
          <LogOutIcon />
          Sair
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
