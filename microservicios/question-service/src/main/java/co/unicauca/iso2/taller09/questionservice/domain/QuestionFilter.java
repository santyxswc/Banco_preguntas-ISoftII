package co.unicauca.iso2.taller09.questionservice.domain;

import co.unicauca.iso2.taller09.common.enums.QuestionStatus;

import java.util.Locale;

/**
 * Criterios de búsqueda del listado de preguntas (HU-03). Todos son opcionales; los nulos
 * no filtran.
 */
public record QuestionFilter(Long authorId, QuestionStatus status, String competency, String topic,
                             String difficulty, String keyword) {

    /** Longitud máxima de un filtro de texto; ningún valor legítimo del catálogo se acerca. */
    public static final int MAX_TEXT_LENGTH = 200;

    /** Rechaza con 400 los filtros de texto desmesurados antes de llevarlos a la consulta. */
    public void requireBounded() {
        for (String text : new String[]{competency, topic, difficulty, keyword}) {
            if (text != null && text.length() > MAX_TEXT_LENGTH) {
                throw QuestionException.badRequest("Los filtros de texto admiten máximo " + MAX_TEXT_LENGTH + " caracteres");
            }
        }
    }

    public static QuestionFilter none() {
        return new QuestionFilter(null, null, null, null, null, null);
    }

    /** Filtros que dependen solo del contenido de la pregunta (los aplica el repositorio). */
    public boolean matchesContent(Question q) {
        return (authorId == null || authorId.equals(q.getAuthorId()))
                && equalsIgnoreCase(competency, q.getCompetency())
                && equalsIgnoreCase(topic, q.getTopic())
                && equalsIgnoreCase(difficulty, q.getDifficulty())
                && q.mentions(keyword);
    }

    /** El estado lo decide lifecycle-service, por eso se filtra después de consultarlo. */
    public boolean matchesStatus(QuestionStatus actual) {
        return status == null || status == actual;
    }

    private static boolean equalsIgnoreCase(String expected, String actual) {
        if (expected == null || expected.isBlank()) {
            return true;
        }
        return actual != null && actual.toLowerCase(Locale.ROOT).equals(expected.trim().toLowerCase(Locale.ROOT));
    }
}
