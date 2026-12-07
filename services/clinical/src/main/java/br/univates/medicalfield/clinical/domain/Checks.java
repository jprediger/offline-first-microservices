package br.univates.medicalfield.clinical.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Acumula erros de validação no formato "campo: mensagem", com o caminho do campo
 * no JSON (snake_case, ex.: "assessments[1].spo2"). Assim o client vê todos os
 * problemas de uma vez, e não um por requisição.
 */
final class Checks {

    static final int MAX_TEXT = 2000;
    static final int MAX_LIST = 50;

    private final List<String> errors;
    private final String prefix;

    Checks() {
        this(new ArrayList<>(), "");
    }

    private Checks(List<String> errors, String prefix) {
        this.errors = errors;
        this.prefix = prefix;
    }

    /** Checks de um objeto aninhado: os erros vão para a mesma lista, com o prefixo. */
    Checks nested(String path) {
        return new Checks(errors, join(prefix, path));
    }

    List<String> errors() {
        return List.copyOf(errors);
    }

    void add(String field, String message) {
        errors.add(join(prefix, field) + ": " + message);
    }

    void required(String field, Object value) {
        if (value == null) {
            add(field, "is required");
        }
    }

    void maxLength(String field, String value, int max) {
        if (value != null && value.length() > max) {
            add(field, "must have at most " + max + " characters");
        }
    }

    void range(String field, Integer value, int min, int max) {
        if (value != null && (value < min || value > max)) {
            add(field, "must be between " + min + " and " + max);
        }
    }

    /** Casas decimais além da escala da coluna numeric seriam arredondadas em silêncio pelo banco. */
    void maxScale(String field, BigDecimal value, int scale) {
        if (value != null && value.stripTrailingZeros().scale() > scale) {
            add(field, "must have at most " + scale + (scale == 1 ? " decimal place" : " decimal places"));
        }
    }

    void range(String field, BigDecimal value, int min, int max) {
        if (value != null && (value.compareTo(BigDecimal.valueOf(min)) < 0 || value.compareTo(BigDecimal.valueOf(max)) > 0)) {
            add(field, "must be between " + min + " and " + max);
        }
    }

    void oneOf(String field, String value, List<String> allowed) {
        if (value != null && !allowed.contains(value)) {
            add(field, "must be one of " + allowed);
        }
    }

    void matches(String field, String value, Pattern pattern, String message) {
        if (value != null && !pattern.matcher(value).matches()) {
            add(field, message);
        }
    }

    /** Lista de textos curtos (alergias, comorbidades...): tamanho e itens. */
    void textList(String field, List<String> values, int maxItemLength) {
        if (values.size() > MAX_LIST) {
            add(field, "must have at most " + MAX_LIST + " items");
            return;
        }
        for (int i = 0; i < values.size(); i++) {
            String item = values.get(i);
            String path = field + "[" + i + "]";
            if (item == null || item.isBlank()) {
                add(path, "must not be blank");
            } else if (item.length() > maxItemLength) {
                add(path, "must have at most " + maxItemLength + " characters");
            }
        }
    }

    /** ids gerados no client não podem se repetir dentro da mesma requisição. */
    static void uniqueIds(Checks checks, String field, List<UUID> ids) {
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            if (id != null && !seen.add(id)) {
                checks.add(field + "[" + i + "].id", "duplicated in the request");
            }
        }
    }

    /** Remove espaços das pontas; texto vazio vira null. */
    static String clean(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    /** null vira lista vazia; itens perdem os espaços das pontas (vazios ficam, para o erro). */
    static List<String> cleanList(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().map(v -> v == null ? null : v.strip()).toList();
    }

    static <T> List<T> orEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static String join(String prefix, String field) {
        if (prefix.isEmpty()) {
            return field;
        }
        return field.isEmpty() ? prefix : prefix + "." + field;
    }
}
