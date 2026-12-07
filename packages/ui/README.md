# @medicalfield/ui: design system dos apps web

Componentes de interface compartilhados entre o `admin` (portal) e o `client` (socorrista).

## Stack

- **Tailwind CSS v4** (plugin `@tailwindcss/vite` em cada app) com o tema em `src/styles/globals.css`, que também
  traz as variantes e animações dos componentes (o `shadcn/tailwind.css`, copiado com `shadcn eject` para não
  depender do pacote da CLI no build).
- **shadcn/ui** (preset `nova`, base Radix): os primitivos ficam em `src/components/`, copiados pela CLI
  e versionados aqui. Para adicionar mais um: `npx shadcn@latest add <nome> -c packages/ui`.
- **lucide-react** para ícones, **Geist** (fonte variável, empacotada no build: funciona offline).
- Testes com **vitest** + **Testing Library** (`src/test-setup.ts` traz os polyfills do jsdom para o Radix).

O pacote é consumido como código-fonte (igual ao `@medicalfield/shared`): o Vite de cada app compila.

## Inventário de componentes

### Primitivos shadcn (`@medicalfield/ui/components/<nome>`)

| Componente | Uso |
|---|---|
| `sidebar` (+ `sheet`, `tooltip`, `skeleton`, `separator`) | navegação lateral do layout ERP; vira gaveta no celular |
| `breadcrumb` | trilha "módulo › tela" no cabeçalho |
| `dropdown-menu`, `avatar` | menu do usuário (nome, registro, papel, tema, sair) |
| `button`, `badge`, `card`, `alert` | ações, situações, blocos de conteúdo e avisos |
| `table`, `skeleton`, `empty`, `spinner` | listagens com estado de carregando e vazio |
| `field`, `label`, `input`, `textarea`, `native-select` | formulários (select nativo: melhor no celular do socorrista) |
| `switch` | chave "Simular conectividade" |
| `dialog` | envio da ficha por e-mail |
| `sonner` | notificações (registro salvo, ficha enviada) |

### Composições do MedicalField (`@medicalfield/ui`)

| Componente | O que faz |
|---|---|
| `AppShell` | layout ERP: sidebar com grupos de navegação, cabeçalho com trilha, ações e menu do usuário |
| `PageHeader` | título, descrição e ações de uma tela |
| `DataTable` | tabela com colunas declarativas, carregando (skeleton) e vazio |
| `LoginScreen` | tela de login dos dois apps (chama `login()` do shared e traduz os erros) |
| `TriageBadge` | cor da triagem (Manchester / START) com o rótulo em português |
| `StatCard` | indicador numérico (pendentes, falhos, totais) |
| `ThemeProvider`, `ThemeToggle` | tema claro, escuro ou do sistema, guardado no `localStorage` |
