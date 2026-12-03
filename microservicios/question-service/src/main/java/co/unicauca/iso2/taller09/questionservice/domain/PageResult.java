package co.unicauca.iso2.taller09.questionservice.domain;

import java.util.List;
import java.util.function.Function;

/** Página de resultados: elementos, número de página (desde 0), tamaño y totales. */
public record PageResult<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    /** Tope del tamaño de página: evita que una sola petición pida todo el banco. */
    public static final int MAX_SIZE = 100;

    /** Rechaza con 400 una paginación fuera de rango: page >= 0 y 1 <= size <= {@value #MAX_SIZE}. */
    public static void requireValid(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw QuestionException.badRequest("Paginación inválida: page >= 0 y 1 <= size <= " + MAX_SIZE);
        }
    }

    public static <T> PageResult<T> of(List<T> all, int page, int size) {
        requireValid(page, size);
        // En long: page * size desborda un int con páginas muy altas y daría índices negativos
        int from = (int) Math.min((long) page * size, all.size());
        int to = (int) Math.min((long) from + size, all.size());
        int totalPages = (int) Math.ceil(all.size() / (double) size);
        return new PageResult<>(List.copyOf(all.subList(from, to)), page, size, all.size(), totalPages);
    }

    public <R> PageResult<R> map(Function<T, R> mapper) {
        return new PageResult<>(content.stream().map(mapper).toList(), page, size, totalElements, totalPages);
    }
}
