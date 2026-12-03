package co.unicauca.iso2.taller09.common.logging;

/**
 * Neutraliza los datos controlados por el usuario antes de escribirlos en el log, para evitar
 * la inyección de entradas falsas (CWE-117): quien envía un salto de línea en un parámetro no
 * debe poder fabricar una línea de log que parezca legítima.
 * <p>
 * Es una clase de utilidad sin estado (patrón <b>Utility / Helper</b>): reemplaza los saltos de
 * línea y demás caracteres de control por {@code _} y recorta los valores demasiado largos.
 * La usan los servicios al registrar identificadores, mensajes de error remotos o contenido
 * que llega en la petición.
 */
public final class LogSanitizer {

    /** Longitud máxima de un valor en una línea de log; el resto se recorta. */
    public static final int MAX_LENGTH = 500;
    private static final String TRUNCATED_SUFFIX = "...";

    private LogSanitizer() {
    }

    /** Devuelve el valor como texto de una sola línea, sin caracteres de control y acotado. */
    public static String clean(Object value) {
        if (value == null) {
            return "null";
        }
        String text = String.valueOf(value);
        boolean truncated = text.length() > MAX_LENGTH;
        int limit = truncated ? MAX_LENGTH : text.length();
        StringBuilder safe = new StringBuilder(limit + TRUNCATED_SUFFIX.length());
        for (int i = 0; i < limit; i++) {
            char c = text.charAt(i);
            // Los separadores de línea Unicode (U+2028 y U+2029) también parten líneas en algunos visores
            safe.append(Character.isISOControl(c) || c == '\u2028' || c == '\u2029' ? '_' : c);
        }
        if (truncated) {
            safe.append(TRUNCATED_SUFFIX);
        }
        return safe.toString();
    }
}
