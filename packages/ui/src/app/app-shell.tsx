import type { ComponentType, MouseEvent, ReactNode } from 'react';
import { ActivityIcon } from 'lucide-react';
import {
  Breadcrumb,
  BreadcrumbItem,
  BreadcrumbList,
  BreadcrumbPage,
  BreadcrumbSeparator,
} from '@medicalfield/ui/components/breadcrumb';
import { Separator } from '@medicalfield/ui/components/separator';
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
  SidebarGroupContent,
  SidebarGroupLabel,
  SidebarHeader,
  SidebarInset,
  SidebarMenu,
  SidebarMenuBadge,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarProvider,
  SidebarRail,
  SidebarTrigger,
  useSidebar,
} from '@medicalfield/ui/components/sidebar';
import { TooltipProvider } from '@medicalfield/ui/components/tooltip';
import { ThemeToggle } from './theme-toggle.tsx';
import { UserMenu, type ShellUser } from './user-menu.tsx';

// Layout ERP dos dois apps: sidebar recolhível (ícones no desktop, gaveta no celular),
// cabeçalho fixo com trilha "grupo › tela", ações da tela, tema e menu do usuário.

export interface NavItem {
  id: string;
  label: string;
  icon: ComponentType<{ className?: string }>;
  /** Com href o item é um link (rota na URL); sem href, um botão (navegação por estado). */
  href?: string;
  /** Contador ao lado do item (ex.: pendentes na fila). Zero ou vazio some. */
  badge?: ReactNode;
}

export interface NavGroup {
  label: string;
  items: NavItem[];
}

export interface AppShellProps {
  appName: string;
  appSubtitle: string;
  nav: NavGroup[];
  activeId: string;
  onNavigate: (id: string) => void;
  user: ShellUser;
  onLogout: () => void;
  /** Ações à direita no cabeçalho (ex.: estado da conexão e sincronizar). */
  headerActions?: ReactNode;
  /** Conteúdo fixo no pé da sidebar (ex.: chave de conectividade). */
  sidebarFooter?: ReactNode;
  children: ReactNode;
}

/** A sidebar grava o estado no cookie `sidebar_state` ao abrir/recolher; aqui ele é lido de volta. */
function sidebarStartsOpen(): boolean {
  const cookie = document.cookie.split('; ').find((c) => c.startsWith('sidebar_state='));
  return cookie?.split('=')[1] !== 'false';
}

export function AppShell(props: AppShellProps) {
  const { nav, activeId, headerActions, children } = props;
  const group = nav.find((g) => g.items.some((i) => i.id === activeId));
  const active = group?.items.find((i) => i.id === activeId);

  return (
    <TooltipProvider delayDuration={0}>
      <SidebarProvider defaultOpen={sidebarStartsOpen()}>
        <AppSidebar {...props} />
        <SidebarInset className="min-w-0">
          <header className="sticky top-0 z-10 flex h-14 shrink-0 items-center gap-2 border-b bg-background/80 px-3 backdrop-blur supports-backdrop-filter:bg-background/60 md:px-4">
            <SidebarTrigger className="-ml-1" />
            <Separator orientation="vertical" className="mr-1 data-[orientation=vertical]:h-4" />
            <Breadcrumb className="min-w-0 flex-1">
              <BreadcrumbList className="flex-nowrap">
                {group && (
                  <>
                    <BreadcrumbItem className="hidden md:inline-flex">{group.label}</BreadcrumbItem>
                    <BreadcrumbSeparator className="hidden md:block" />
                  </>
                )}
                <BreadcrumbItem className="min-w-0 max-sm:sr-only">
                  <BreadcrumbPage className="truncate">{active?.label}</BreadcrumbPage>
                </BreadcrumbItem>
              </BreadcrumbList>
            </Breadcrumb>
            <div className="flex items-center gap-1.5">
              {headerActions}
              <ThemeToggle />
              <Separator orientation="vertical" className="mx-1 data-[orientation=vertical]:h-4" />
              <UserMenu user={props.user} onLogout={props.onLogout} />
            </div>
          </header>
          <div className="flex flex-1 flex-col gap-4 p-4 md:p-6">{children}</div>
        </SidebarInset>
      </SidebarProvider>
    </TooltipProvider>
  );
}

function AppSidebar({ appName, appSubtitle, nav, activeId, onNavigate, sidebarFooter }: AppShellProps) {
  const { isMobile, setOpenMobile } = useSidebar();

  const go = (e: MouseEvent, id: string, isLink: boolean) => {
    // Ctrl/Cmd/Shift + clique num link abre em outra aba, como num link comum. Num botão não há aba.
    if (isLink && (e.metaKey || e.ctrlKey || e.shiftKey || e.button !== 0)) return;
    e.preventDefault();
    onNavigate(id);
    if (isMobile) setOpenMobile(false);
  };

  return (
    <Sidebar collapsible="icon">
      <SidebarHeader>
        <SidebarMenu>
          <SidebarMenuItem>
            {/* Só a marca: um div com o visual do item (asChild), sem virar botão no Tab. */}
            <SidebarMenuButton asChild size="lg" className="hover:bg-transparent active:bg-transparent">
              <div>
                <div className="flex aspect-square size-8 items-center justify-center rounded-lg bg-sidebar-primary text-sidebar-primary-foreground">
                  <ActivityIcon className="size-4" />
                </div>
                <div className="grid flex-1 text-left leading-tight">
                  <span className="truncate font-semibold">{appName}</span>
                  <span className="truncate text-xs text-muted-foreground">{appSubtitle}</span>
                </div>
              </div>
            </SidebarMenuButton>
          </SidebarMenuItem>
        </SidebarMenu>
      </SidebarHeader>
      <SidebarContent>
        <nav aria-label="Navegação principal">
          {nav.map((g) => (
            <SidebarGroup key={g.label}>
              <SidebarGroupLabel>{g.label}</SidebarGroupLabel>
              <SidebarGroupContent>
                <SidebarMenu>
                  {g.items.map((item) => {
                    const isActive = item.id === activeId;
                    const content = (
                      <>
                        <item.icon />
                        <span>{item.label}</span>
                      </>
                    );
                    return (
                      <SidebarMenuItem key={item.id}>
                        {item.href ? (
                          <SidebarMenuButton asChild isActive={isActive} tooltip={item.label}>
                            <a href={item.href} aria-current={isActive ? 'page' : undefined} onClick={(e) => go(e, item.id, true)}>
                              {content}
                            </a>
                          </SidebarMenuButton>
                        ) : (
                          <SidebarMenuButton
                            isActive={isActive}
                            tooltip={item.label}
                            aria-current={isActive ? 'page' : undefined}
                            onClick={(e) => go(e, item.id, false)}
                          >
                            {content}
                          </SidebarMenuButton>
                        )}
                        {item.badge !== undefined && item.badge !== 0 && item.badge !== '' && (
                          <SidebarMenuBadge>{item.badge}</SidebarMenuBadge>
                        )}
                      </SidebarMenuItem>
                    );
                  })}
                </SidebarMenu>
              </SidebarGroupContent>
            </SidebarGroup>
          ))}
        </nav>
      </SidebarContent>
      {sidebarFooter && <SidebarFooter>{sidebarFooter}</SidebarFooter>}
      <SidebarRail />
    </Sidebar>
  );
}
