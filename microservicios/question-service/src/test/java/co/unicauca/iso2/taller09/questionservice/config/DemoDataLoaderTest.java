package co.unicauca.iso2.taller09.questionservice.config;

import co.unicauca.iso2.taller09.common.dto.CreateQuestionRequest;
import co.unicauca.iso2.taller09.common.dto.OptionDTO;
import co.unicauca.iso2.taller09.questionservice.domain.Question;
import co.unicauca.iso2.taller09.questionservice.repository.InMemoryQuestionRepository;
import co.unicauca.iso2.taller09.questionservice.repository.QuestionRepository;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pruebas del cargador del banco de demostración y de la calidad del archivo versionado. */
class DemoDataLoaderTest {

    private static final Set<String> COMPETENCIAS = Set.of("Diseño de software", "Ingeniería de requisitos",
            "Bases de datos", "Programación", "Redes y comunicaciones", "Gestión de proyectos");

    @Test
    void cargaElBancoCompletoEnUnaBaseVacia() {
        QuestionRepository repositorio = new InMemoryQuestionRepository();

        new DemoDataLoader(repositorio).run();

        assertEquals(DemoDataLoader.leerBanco().size(), repositorio.count());
    }

    @Test
    void volverAArrancarNoDuplicaPreguntas() {
        QuestionRepository repositorio = new InMemoryQuestionRepository();
        DemoDataLoader cargador = new DemoDataLoader(repositorio);

        cargador.run();
        long trasElPrimerArranque = repositorio.count();
        cargador.run();

        assertEquals(trasElPrimerArranque, repositorio.count());
    }

    @Test
    void unaBaseYaCargadaRecibeSoloLasQueLeFaltan() {
        QuestionRepository repositorio = new InMemoryQuestionRepository();
        List<CreateQuestionRequest> banco = DemoDataLoader.leerBanco();
        new DemoDataLoader(repositorio).run();
        long completo = repositorio.count();

        QuestionRepository parcial = new InMemoryQuestionRepository();
        parcial.save(co.unicauca.iso2.taller09.questionservice.domain.QuestionBuilder.from(banco.get(0)).build());
        new DemoDataLoader(parcial).run();

        assertEquals(completo, parcial.count());
    }

    @Test
    void cadaPreguntaDelBancoCumpleLasReglasEstructurales() {
        List<CreateQuestionRequest> banco = DemoDataLoader.leerBanco();

        assertTrue(banco.size() >= 30, "El banco de demostración debe tener al menos 30 preguntas");
        Set<String> enunciados = new HashSet<>();
        for (CreateQuestionRequest p : banco) {
            String id = p.getText();
            assertTrue(enunciados.add(id.trim().toLowerCase()), "Enunciado repetido: " + id);
            assertTrue(p.getText().trim().length() >= 15, id);
            assertTrue(p.getContext().trim().length() >= 20, id);
            assertTrue(p.getJustification().trim().length() >= 20, id);
            assertTrue(!p.getBibliography().isBlank(), id);
            assertTrue(COMPETENCIAS.contains(p.getCompetency()), id);
            assertTrue(!p.getTopic().isBlank(), id);
            assertTrue(Set.of("BAJO", "MEDIO", "ALTO").contains(p.getDifficulty()), id);
            assertTrue(p.getAuthorId() == 2L || p.getAuthorId() == 3L, id);
            assertEquals(4, p.getOptions().size(), id);
            Set<String> textos = p.getOptions().stream().map(o -> o.getText().trim().toLowerCase()).collect(Collectors.toSet());
            assertEquals(4, textos.size(), "Opciones repetidas: " + id);
            assertTrue(p.getOptions().stream().map(OptionDTO::getId).anyMatch(p.getCorrectOptionId()::equals), id);
        }
    }

    @Test
    void elBancoCubreTodasLasCompetenciasYNiveles() {
        List<CreateQuestionRequest> banco = DemoDataLoader.leerBanco();

        assertEquals(COMPETENCIAS, banco.stream().map(CreateQuestionRequest::getCompetency).collect(Collectors.toSet()));
        assertEquals(Set.of("BAJO", "MEDIO", "ALTO"),
                banco.stream().map(CreateQuestionRequest::getDifficulty).collect(Collectors.toSet()));
        // La respuesta correcta no está siempre en la misma posición
        assertEquals(Set.of("A", "B", "C", "D"),
                banco.stream().map(CreateQuestionRequest::getCorrectOptionId).collect(Collectors.toSet()));
    }

    @Test
    void lasPreguntasSeCarganEnBorrador() {
        QuestionRepository repositorio = new InMemoryQuestionRepository();

        new DemoDataLoader(repositorio).run();

        assertTrue(repositorio.findAll().stream().map(Question::getStatus).allMatch(s -> s.name().equals("DRAFT")));
    }
}
