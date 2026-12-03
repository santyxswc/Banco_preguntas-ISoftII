package co.unicauca.iso2.taller09.questionservice.logging;

import co.unicauca.iso2.taller09.common.logging.LogSanitizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pruebas unitarias de la neutralización de datos del usuario antes de escribirlos en el log. */
class LogSanitizerTest {

    @Test
    @DisplayName("Un salto de línea no puede fabricar una entrada de log falsa")
    void neutralizaSaltosDeLinea() {
        String limpio = LogSanitizer.clean("abc\r\n2026-01-01 INFO Pregunta 1 aprobada por el administrador");

        assertFalse(limpio.contains("\n"));
        assertFalse(limpio.contains("\r"));
        assertEquals("abc__2026-01-01 INFO Pregunta 1 aprobada por el administrador", limpio);
    }

    @Test
    @DisplayName("También neutraliza tabuladores, escapes de terminal y separadores de línea Unicode")
    void neutralizaCaracteresDeControl() {
        assertEquals("a_b_c_d_e", LogSanitizer.clean("a\tb\u001Bc\u2028d\u0085e"));
        assertEquals("[uno_dos, tres]", LogSanitizer.clean(List.of("uno\ndos", "tres")));
    }

    @Test
    @DisplayName("Conserva el texto normal, con tildes, y tolera nulos")
    void conservaElTextoNormal() {
        assertEquals("La bibliografía es obligatoria. ¿Año?", LogSanitizer.clean("La bibliografía es obligatoria. ¿Año?"));
        assertEquals("42", LogSanitizer.clean(42L));
        assertEquals("null", LogSanitizer.clean(null));
    }

    @Test
    @DisplayName("Recorta los valores demasiado largos para que no inunden el log")
    void recortaValoresLargos() {
        String limpio = LogSanitizer.clean("x".repeat(LogSanitizer.MAX_LENGTH + 50));

        assertEquals(LogSanitizer.MAX_LENGTH + 3, limpio.length());
        assertTrue(limpio.endsWith("..."));
        assertEquals(LogSanitizer.MAX_LENGTH, LogSanitizer.clean("y".repeat(LogSanitizer.MAX_LENGTH)).length());
    }
}
