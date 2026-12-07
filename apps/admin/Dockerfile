# Contexto de build: raiz do repositório (npm workspaces + packages/shared e packages/ui).
FROM node:22-alpine AS build
WORKDIR /repo
COPY package.json package-lock.json tsconfig.base.json ./
COPY packages/shared/package.json packages/shared/
COPY packages/ui/package.json packages/ui/
COPY apps/admin/package.json apps/admin/
COPY apps/client/package.json apps/client/
RUN npm ci -w @medicalfield/admin -w @medicalfield/shared -w @medicalfield/ui --include-workspace-root
COPY packages/shared packages/shared
COPY packages/ui packages/ui
COPY apps/admin apps/admin
RUN npm run build -w @medicalfield/admin

FROM nginx:1.29-alpine
COPY apps/admin/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /repo/apps/admin/dist /usr/share/nginx/html
EXPOSE 80
