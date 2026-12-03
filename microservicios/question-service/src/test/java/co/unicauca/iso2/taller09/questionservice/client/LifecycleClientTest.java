package co.unicauca.iso2.taller09.questionservice.client;

import co.unicauca.iso2.taller09.common.enums.QuestionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Pruebas del adaptador REST hacia lifecycle-service con un servidor simulado
 * ({@link MockRestServiceServer}): no requieren levantar el servicio real.
 */
class LifecycleClientTest {

    private MockRestServiceServer server;
    private LifecycleClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new LifecycleClient(restTemplate, "http://lifecycle");
    }

    @Test
    @DisplayName("R17: los estados se piden por lotes acotados, nunca todos los ids en una sola URL")
    void consultaLosEstadosPorLotes() {
        List<Long> ids = LongStream.rangeClosed(1, 2L * LifecycleClient.BATCH_SIZE + 50).boxed().toList();
        server.expect(times(3), request -> {
            String lote = request.getURI().getQuery().substring("ids=".length());
            assertTrue(lote.split(",").length <= LifecycleClient.BATCH_SIZE, "lote demasiado grande: " + lote.split(",").length);
        }).andRespond(withSuccess("[{\"questionId\": 1, \"state\": \"APPROVED\"}]", MediaType.APPLICATION_JSON));

        Map<Long, QuestionStatus> estados = client.statesOf(ids);

        server.verify();
        assertEquals(QuestionStatus.APPROVED, estados.get(1L));
    }

    @Test
    @DisplayName("Con pocos ids basta una sola llamada y sin ids no se llama a lifecycle-service")
    void unaSolaLlamadaSiCabeEnUnLote() {
        server.expect(times(1), requestTo("http://lifecycle/lifecycle?ids=7,8"))
                .andRespond(withSuccess("[{\"questionId\": 7, \"state\": \"DRAFT\"}, {\"questionId\": 8, \"state\": \"REJECTED\"}]",
                        MediaType.APPLICATION_JSON));

        assertEquals(Map.of(7L, QuestionStatus.DRAFT, 8L, QuestionStatus.REJECTED), client.statesOf(List.of(7L, 8L, 7L)));
        assertTrue(client.statesOf(List.of()).isEmpty());
        server.verify();
    }
}
