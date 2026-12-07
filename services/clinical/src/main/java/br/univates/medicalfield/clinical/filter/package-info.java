/**
 * Elos HTTP da Chain of Responsibility do clinical, na ordem do @Order:
 * RequestIdFilter → AccessLogFilter → JwtFilter → rota (docs/log-contract.md).
 * Sem Spring Security: a cadeia é só a FilterChain do Servlet (docs/padroes-de-projeto.md §4.3).
 */
package br.univates.medicalfield.clinical.filter;
