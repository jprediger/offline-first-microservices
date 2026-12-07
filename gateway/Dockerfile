# syntax=docker/dockerfile:1.7
# Gateway: nginx + a página de documentação da API (Scalar) em /docs.
FROM nginx:1.29-alpine

# Bundle do Scalar com versão e checksum fixos: a página não depende de CDN em tempo
# de execução (a VM da apresentação pode estar sem internet). Para atualizar, troque
# a versão e o sha256 (sha256sum do standalone.js da nova versão).
ARG SCALAR_VERSION=1.87.0
ADD --checksum=sha256:3741576b93012c57dea6454651bd9f008ef015ff1ffa899d25c86060898b5502 \
    https://cdn.jsdelivr.net/npm/@scalar/api-reference@${SCALAR_VERSION}/dist/browser/standalone.js \
    /usr/share/nginx/docs/scalar.js
COPY docs/ /usr/share/nginx/docs/
# ADD de URL cria o arquivo com permissão 600: o worker do nginx não conseguiria ler.
RUN chmod -R a+rX /usr/share/nginx/docs

COPY nginx.conf /etc/nginx/nginx.conf
