package co.unicauca.iso2.taller09.lifecycleservice;

import co.unicauca.iso2.taller09.common.dto.QuestionStateDTO;
import co.unicauca.iso2.taller09.common.enums.QuestionStatus;
import co.unicauca.iso2.taller09.lifecycleservice.domain.QuestionState;
import co.unicauca.iso2.taller09.lifecycleservice.repository.LifecycleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import co.unicauca.iso2.taller09.lifecycleservice.controller.LifecycleController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureTestRestTemplate
@AutoConfigureMockMvc
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:lifecycle-controller-test;DB_CLOSE_DELAY=-1")
class LifecycleControllerTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private LifecycleRepository lifecycleRepository;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void testAprobarPreguntaEnDraftDebeFallar() {
        // Caso de prueba explícito del taller: "Aprobar una pregunta en DRAFT -> Transición rechazada"
        Long questionId = 999L;
        lifecycleRepository.saveState(new QuestionState(null, questionId, QuestionStatus.DRAFT, "SYSTEM", "Borrador"));

        Map<String, String> request = Map.of(
                "targetState", "APPROVED",
                "changedBy", "Admin",
                "message", "Intento ilegal de aprobar en DRAFT"
        );

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/lifecycle/" + questionId + "/transition", request, Map.class);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("TRANSICION_NO_PERMITIDA", response.getBody().get("error"));
    }

    @Test
    void testTransicionValidaPendingReviewAInReview() {
        Long questionId = 998L;
        lifecycleRepository.saveState(new QuestionState(null, questionId, QuestionStatus.PENDING_REVIEW, "SYSTEM", "Pendiente"));

        Map<String, String> request = Map.of(
                "targetState", "IN_REVIEW",
                "changedBy", "Admin",
                "message", "Revisor asignado"
        );

        ResponseEntity<QuestionStateDTO> response = restTemplate.postForEntity(
                "/lifecycle/" + questionId + "/transition", request, QuestionStateDTO.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(QuestionStatus.IN_REVIEW, response.getBody().getState());
    }

    @Test
    void testConsultaDeEstadosEnLote() {
        lifecycleRepository.saveState(new QuestionState(null, 997L, QuestionStatus.APPROVED, "SYSTEM", "Aprobada"));

        ResponseEntity<QuestionStateDTO[]> response = restTemplate.getForEntity(
                "/lifecycle?ids=997,996,997", QuestionStateDTO[].class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(2, response.getBody().length);
        assertEquals(QuestionStatus.APPROVED, response.getBody()[0].getState());
        assertEquals(QuestionStatus.DRAFT, response.getBody()[1].getState());
    }

    @Test
    void testConsultarElEstadoNoLoRegistra() {
        // R3: leer el estado de un id arbitrario informa DRAFT pero no crea filas en la base de datos
        ResponseEntity<QuestionStateDTO> response = restTemplate.getForEntity("/lifecycle/123456", QuestionStateDTO.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(QuestionStatus.DRAFT, response.getBody().getState());
        assertEquals(123456L, response.getBody().getQuestionId());
        assertTrue(lifecycleRepository.findStateByQuestionId(123456L).isEmpty());

        restTemplate.getForEntity("/lifecycle?ids=123457,123458", QuestionStateDTO[].class);
        assertTrue(lifecycleRepository.findStateByQuestionId(123457L).isEmpty());
        assertTrue(lifecycleRepository.findStateByQuestionId(123458L).isEmpty());
    }

    @Test
    void testConsultarElEstadoDevuelveElRegistrado() {
        lifecycleRepository.saveState(new QuestionState(null, 995L, QuestionStatus.REJECTED, "Revisor 4", "Rechazada"));

        ResponseEntity<QuestionStateDTO> response = restTemplate.getForEntity("/lifecycle/995", QuestionStateDTO.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(QuestionStatus.REJECTED, response.getBody().getState());
    }

    @Test
    void testIdentificadorInvalidoDevuelve400() {
        assertEquals(HttpStatus.BAD_REQUEST, restTemplate.getForEntity("/lifecycle/0", Map.class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, restTemplate.getForEntity("/lifecycle/-7", Map.class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, restTemplate.getForEntity("/lifecycle?ids=1,-2", Map.class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, restTemplate.postForEntity("/lifecycle/-7/transition",
                Map.of("targetState", "PENDING_REVIEW"), Map.class).getStatusCode());
        assertTrue(lifecycleRepository.findStateByQuestionId(-7L).isEmpty());
    }

    @Test
    void testConsultaEnLoteTieneTope() {
        String dentroDelTope = LongStream.rangeClosed(1, LifecycleController.MAX_IDS_POR_CONSULTA)
                .mapToObj(String::valueOf).collect(Collectors.joining(","));
        String fueraDelTope = dentroDelTope + "," + (LifecycleController.MAX_IDS_POR_CONSULTA + 1);

        assertEquals(HttpStatus.OK, restTemplate.getForEntity("/lifecycle?ids=" + dentroDelTope, QuestionStateDTO[].class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, restTemplate.getForEntity("/lifecycle?ids=" + fueraDelTope, Map.class).getStatusCode());
    }

    @Test
    void testElServicioNoRespondeCabecerasCors() throws Exception {
        // Con MockMvc: el cliente HTTP del JDK que usa TestRestTemplate descarta la cabecera Origin
        mockMvc.perform(get("/lifecycle/994").header("Origin", "http://sitio-ajeno.example"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
