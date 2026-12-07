package br.univates.medicalfield.clinical.domain;

import java.util.List;
import java.util.Map;

/** Valores aceitos pelos CHECKs de db/init/02_tables.sql. Mudou lá, muda aqui. */
public final class Vocabulary {

    public static final List<String> SEX = List.of("male", "female", "unknown");
    public static final List<String> BLOOD_TYPES = List.of("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");
    public static final List<String> TRIAGE_PROTOCOLS = List.of("manchester", "start");
    /** Manchester: vermelho a azul. START: vermelho, amarelo, verde e preto. */
    public static final Map<String, List<String>> TRIAGE_COLORS = Map.of(
            "manchester", List.of("red", "orange", "yellow", "green", "blue"),
            "start", List.of("red", "yellow", "green", "black"));
    public static final List<String> DOSE_UNITS = List.of("mg", "mcg", "g", "mL", "IU", "drops", "puffs");
    public static final List<String> ROUTES = List.of("intravenous", "intramuscular", "subcutaneous", "oral",
            "sublingual", "intraosseous", "inhalation", "intranasal", "topical", "rectal");

    private Vocabulary() {
    }
}
