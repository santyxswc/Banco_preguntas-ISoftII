package co.unicauca.iso2.taller09.questionservice.config;

import co.unicauca.iso2.taller09.common.dto.CreateQuestionRequest;
import co.unicauca.iso2.taller09.questionservice.domain.Question;
import co.unicauca.iso2.taller09.questionservice.domain.QuestionBuilder;
import co.unicauca.iso2.taller09.questionservice.repository.QuestionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Carga el banco de preguntas de demostración desde {@code demo/preguntas-demo.json}: preguntas en
 * borrador de los autores 2 y 3 del user-service, repartidas entre las seis competencias del catálogo.
 * <p>
 * Es idempotente: en cada arranque solo inserta las preguntas cuyo enunciado todavía no existe, de
 * modo que un equipo nuevo recibe el banco completo y uno ya cargado recibe solo las que le faltan,
 * sin duplicar ni tocar las preguntas creadas a mano. Se desactiva con
 * {@code questions.demo-data.enabled=false}.
 * <p>
 * Patrón: usa el Builder del dominio ({@link QuestionBuilder}) para construir cada pregunta.
 */
@Component
@ConditionalOnProperty(name = "questions.demo-data.enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataLoader implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataLoader.class);
    static final String RECURSO = "demo/preguntas-demo.json";

    private final QuestionRepository repository;

    public DemoDataLoader(QuestionRepository repository) {
        this.repository = repository;
    }

    @Override
    public void run(String... args) {
        Set<String> existentes = repository.findAll().stream()
                .map(Question::getText)
                .map(DemoDataLoader::normalizar)
                .collect(Collectors.toSet());
        int nuevas = 0;
        for (CreateQuestionRequest pregunta : leerBanco()) {
            // add() devuelve false si el enunciado ya estaba: ni se duplica lo guardado ni lo repetido en el archivo
            if (existentes.add(normalizar(pregunta.getText()))) {
                repository.save(QuestionBuilder.from(pregunta).build());
                nuevas++;
            }
        }
        if (nuevas > 0) {
            log.info("Datos de demostración: {} preguntas nuevas cargadas ({} en total)", nuevas, repository.count());
        }
    }

    /** Lee el banco versionado en el repositorio. */
    static List<CreateQuestionRequest> leerBanco() {
        try (InputStream entrada = new ClassPathResource(RECURSO).getInputStream()) {
            return List.of(JsonMapper.builder().build().readValue(entrada, CreateQuestionRequest[].class));
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + RECURSO, e);
        }
    }

    private static String normalizar(String enunciado) {
        return enunciado == null ? "" : enunciado.trim().toLowerCase();
    }
}
