package br.univates.medicalfield.clinical.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * Corpo do POST /pessoa. O id é opcional: o client offline manda o UUID que gerou;
 * sem id, o servidor gera. Vítima sem identificação: name = "Não identificado" e
 * estimated_age no lugar de birth_date.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record NewPatient(
        UUID id,
        String name,
        LocalDate birthDate,
        Integer estimatedAge,
        String sex,
        String cpf,
        String cns,
        String phone,
        String email,
        String emergencyContactName,
        String emergencyContactPhone) {

    private static final Pattern CPF = Pattern.compile("\\d{11}");
    private static final Pattern CNS = Pattern.compile("\\d{15}");
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");

    public NewPatient {
        name = Checks.clean(name);
        sex = Checks.clean(sex) == null ? "unknown" : Checks.clean(sex);
        cpf = Checks.clean(cpf);
        cns = Checks.clean(cns);
        phone = Checks.clean(phone);
        email = Checks.clean(email);
        emergencyContactName = Checks.clean(emergencyContactName);
        emergencyContactPhone = Checks.clean(emergencyContactPhone);
    }

    public List<String> validate(LocalDate today) {
        Checks c = new Checks();
        c.required("name", name);
        c.maxLength("name", name, 200);
        if (birthDate != null && birthDate.isAfter(today)) {
            c.add("birth_date", "must not be in the future");
        }
        c.range("estimated_age", estimatedAge, 0, 130);
        c.oneOf("sex", sex, Vocabulary.SEX);
        c.matches("cpf", cpf, CPF, "must have 11 digits");
        c.matches("cns", cns, CNS, "must have 15 digits");
        c.maxLength("phone", phone, 30);
        c.maxLength("email", email, 254);
        c.matches("email", email, EMAIL, "is invalid");
        c.maxLength("emergency_contact_name", emergencyContactName, 200);
        c.maxLength("emergency_contact_phone", emergencyContactPhone, 30);
        return c.errors();
    }
}
