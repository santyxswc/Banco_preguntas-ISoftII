package co.unicauca.iso2.taller09.questionservice.controller;

import co.unicauca.iso2.taller09.common.dto.OperationResultDTO;
import co.unicauca.iso2.taller09.common.dto.ValidationResult;
import co.unicauca.iso2.taller09.common.enums.OperationStatus;
import co.unicauca.iso2.taller09.common.enums.QuestionStatus;
import co.unicauca.iso2.taller09.questionservice.application.QuestionAuthoringFacade;
import co.unicauca.iso2.taller09.questionservice.client.LifecycleClient;
import co.unicauca.iso2.taller09.questionservice.domain.QuestionBuilder;
import co.unicauca.iso2.taller09.questionservice.domain.port.QuestionLifecycle;
import co.unicauca.iso2.taller09.questionservice.repository.InMemoryQuestionRepository;
import co.unicauca.iso2.taller09.questionservice.repository.QuestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas de la API REST de Autoría con la identidad que propaga el gateway en las cabeceras
 * {@code X-User-Id} y {@code X-User-Roles}. Usa MockMvc sobre el controlador real y la fachada
 * real, con dobles en memoria para el repositorio, validation-service y lifecycle-service
 * (no levanta Spring ni ningún servicio).
 */
class QuestionControllerTest {

    private static final String AUTOR = "2";
    private static final String OTRO_AUTOR = "3";
    private static final String OPERACION = "0b0e6f0c-6a0e-4a53-9a57-2f7f4f6f0a11";

    private QuestionRepository repository;
    private Map<String, OperationResultDTO> operaciones;
    private MockMvc mvc;
    private Long pregunta;

    @BeforeEach
    void setUp() {
        repository = new InMemoryQuestionRepository();
        operaciones = new HashMap<>();
        QuestionAuthoringFacade facade = new QuestionAuthoringFacade(repository, req -> ValidationResult.ok(),
                new LifecycleEnBorrador(), command -> { });
        LifecycleClient lifecycleClient = new LifecycleClient(null, "http://lifecycle") {
            @Override
            public Optional<OperationResultDTO> operation(String operationId) {
                return Optional.ofNullable(operaciones.get(operationId));
            }
        };
        mvc = MockMvcBuilders.standaloneSetup(new QuestionController(facade, lifecycleClient))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
        pregunta = repository.save(QuestionBuilder.aQuestion().author(2L)
                .statement("¿Qué patrón separa la construcción de un objeto de su representación?")
                .correctOption("A").justification("Builder arma el objeto paso a paso.").build()).getId();
    }

    @Test
    @DisplayName("R1: un estudiante que lee una pregunta por id recibe 403 y no ve la respuesta correcta")
    void estudianteLeePreguntaPorIdRecibe403() throws Exception {
        mvc.perform(get("/questions/" + pregunta).header("X-User-Id", "6").header("X-User-Roles", "ESTUDIANTE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(QuestionAuthoringFacade.MENSAJE_DETALLE_AJENO))
                .andExpect(jsonPath("$.correctOptionId").doesNotExist())
                .andExpect(jsonPath("$.justification").doesNotExist());
    }

    @Test
    @DisplayName("R1: un docente o un autor distinto del dueño tampoco leen el detalle")
    void autorAjenoRecibe403() throws Exception {
        mvc.perform(get("/questions/" + pregunta).header("X-User-Id", OTRO_AUTOR).header("X-User-Roles", "AUTOR,DOCENTE"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/questions/" + pregunta).header("X-User-Id", "7").header("X-User-Roles", "DOCENTE"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/questions/" + pregunta).header("X-User-Id", "8"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("R1: el dueño, el administrador y el revisor leen el detalle completo")
    void duenoAdminYRevisorReciben200() throws Exception {
        mvc.perform(get("/questions/" + pregunta).header("X-User-Id", AUTOR).header("X-User-Roles", "AUTOR,DOCENTE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correctOptionId").value("A"));
        mvc.perform(get("/questions/" + pregunta).header("X-User-Id", "1").header("X-User-Roles", "ADMINISTRADOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorId").value(2));
        mvc.perform(get("/questions/" + pregunta).header("X-User-Id", "4").header("X-User-Roles", "REVISOR,DOCENTE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.justification").value("Builder arma el objeto paso a paso."));
    }

    @Test
    @DisplayName("R1: una llamada interna entre servicios, sin identidad, sigue leyendo la pregunta")
    void llamadaInternaSinIdentidadRecibe200() throws Exception {
        mvc.perform(get("/questions/" + pregunta))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(pregunta))
                .andExpect(jsonPath("$.authorId").value(2));
        mvc.perform(get("/questions/999").header("X-User-Id", "6").header("X-User-Roles", "ESTUDIANTE"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("R2: con identidad, la pregunta queda a nombre del autenticado aunque el cuerpo diga otro autor")
    void crearConAuthorIdAjenoQuedaANombreDelAutenticado() throws Exception {
        mvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON).content(cuerpo(OTRO_AUTOR))
                        .header("X-User-Id", AUTOR).header("X-User-Roles", "AUTOR"))
                .andExpect(status().isCreated());

        assertEquals(2, repository.findByAuthorId(2L).size());
        assertEquals(0, repository.findByAuthorId(3L).size());
    }

    @Test
    @DisplayName("R2: sin identidad (llamada interna) se conserva el autor que indica el cuerpo")
    void crearSinIdentidadConservaAuthorIdDelCuerpo() throws Exception {
        mvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON).content(cuerpo(OTRO_AUTOR)))
                .andExpect(status().isCreated());

        assertEquals(1, repository.findByAuthorId(3L).size());
    }

    @Test
    @DisplayName("R17: size y page fuera de rango devuelven 400; una página enorme no desborda")
    void sizeFueraDeRangoDevuelve400() throws Exception {
        mvc.perform(get("/questions").param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get("/questions").param("size", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/questions").param("size", "2147483647")).andExpect(status().isBadRequest());
        mvc.perform(get("/questions").param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/questions").param("keyword", "x".repeat(201))).andExpect(status().isBadRequest());

        mvc.perform(get("/questions").param("page", "2147483647").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/questions").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    @DisplayName("R20: un cuerpo o parámetro mal formado responde un mensaje genérico, sin clases ni campos internos")
    void solicitudMalFormadaNoRevelaDetalles() throws Exception {
        mvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON).content("{\"options\": \"no-es-lista\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(ApiExceptionHandler.MENSAJE_SOLICITUD_INVALIDA))
                .andExpect(jsonPath("$.message", not(containsString("co.unicauca"))))
                .andExpect(jsonPath("$.message", not(containsString("JSON"))));
        mvc.perform(get("/questions").param("size", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(ApiExceptionHandler.MENSAJE_SOLICITUD_INVALIDA));
        mvc.perform(get("/questions/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", not(containsString("java.lang"))));
    }

    @Test
    @DisplayName("El resultado de una operación asíncrona solo lo consultan el autor, el administrador o una llamada interna")
    void operacionAjenaDevuelve403() throws Exception {
        operaciones.put(OPERACION, new OperationResultDTO(OPERACION, pregunta, "SUBMIT_FOR_REVIEW",
                OperationStatus.COMPLETED, "ok", LocalDateTime.now(), LocalDateTime.now()));

        mvc.perform(get("/questions/operations/" + OPERACION).header("X-User-Id", OTRO_AUTOR).header("X-User-Roles", "AUTOR"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/questions/operations/" + OPERACION).header("X-User-Id", "6").header("X-User-Roles", "ESTUDIANTE"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/questions/operations/" + OPERACION).header("X-User-Id", AUTOR).header("X-User-Roles", "AUTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(get("/questions/operations/" + OPERACION).header("X-User-Id", "1").header("X-User-Roles", "ADMINISTRADOR"))
                .andExpect(status().isOk());
        mvc.perform(get("/questions/operations/" + OPERACION))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Un operationId mal formado se rechaza con 400 y uno desconocido responde 404")
    void operacionConIdMalFormadoDevuelve400() throws Exception {
        mvc.perform(get("/questions/operations/{id}", "abc\nINFO linea falsa"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/questions/operations/{id}", "x".repeat(65)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/questions/operations/" + OPERACION).header("X-User-Id", AUTOR))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("El servicio no responde cabeceras CORS: de eso se encarga el gateway")
    void sinCabecerasCors() throws Exception {
        mvc.perform(get("/questions/catalog").header("Origin", "http://sitio-ajeno.example"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    private static String cuerpo(String autor) {
        return """
                {"context": "Contexto de la pregunta con suficiente longitud para el DCE.",
                 "text": "¿Qué patrón separa la construcción de un objeto complejo de su representación?",
                 "options": [{"id": "A", "text": "Builder"}, {"id": "B", "text": "Observer"},
                             {"id": "C", "text": "Facade"}, {"id": "D", "text": "Adapter"}],
                 "correctOptionId": "A", "justification": "Builder construye el objeto paso a paso.",
                 "bibliography": "Gamma et al., 1994", "competency": "Diseño de software",
                 "topic": "Patrones", "subtopic": "Creacionales", "difficulty": "MEDIO",
                 "authorId": %s}
                """.formatted(autor);
    }

    /** Doble de lifecycle-service: toda pregunta está en borrador. */
    private static class LifecycleEnBorrador implements QuestionLifecycle {
        @Override
        public QuestionStatus stateOf(Long questionId) {
            return QuestionStatus.DRAFT;
        }

        @Override
        public void reopenForImprovement(Long questionId, Long authorId, int version) {
        }

        @Override
        public Map<Long, QuestionStatus> statesOf(Collection<Long> questionIds) {
            return Map.of();
        }
    }
}
