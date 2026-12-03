package co.unicauca.iso2.taller09.validationservice;

import co.unicauca.iso2.taller09.common.dto.CreateQuestionRequest;
import co.unicauca.iso2.taller09.common.dto.OptionDTO;
import co.unicauca.iso2.taller09.common.dto.ValidationResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureTestRestTemplate
@AutoConfigureMockMvc
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ValidationControllerTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void testPreguntaValida() {
        CreateQuestionRequest req = new CreateQuestionRequest(
                "Un equipo necesita variar la abstracción y la implementación de forma independiente.",
                "¿Cuál es el patrón GoF adecuado para desacoplar una jerarquía de clases de su implementación?",
                List.of(
                        new OptionDTO("A", "Patrón Bridge"),
                        new OptionDTO("B", "Patrón Singleton"),
                        new OptionDTO("C", "Patrón Observer"),
                        new OptionDTO("D", "Patrón Decorator")
                ),
                "A",
                "Bridge separa la abstracción de su implementación para que ambas varíen.",
                "Gamma et al. Design Patterns, 1994",
                "Diseño de software", "Patrones de diseño", "Patrones estructurales", "MEDIO",
                2L
        );

        ResponseEntity<ValidationResult> response = restTemplate.postForEntity("/validate", req, ValidationResult.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().isValid());
        assertTrue(response.getBody().getErrors().isEmpty());
    }

    @Test
    void testPreguntaInvalidaComodinYFaltanOpciones() {
        CreateQuestionRequest req = new CreateQuestionRequest(
                "Texto corto",
                List.of(
                        new OptionDTO("A", "Opción A"),
                        new OptionDTO("B", "Todas las anteriores")
                ),
                "A",
                2L
        );

        ResponseEntity<ValidationResult> response = restTemplate.postForEntity("/validate", req, ValidationResult.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isValid());
        assertFalse(response.getBody().getErrors().isEmpty());
    }

    @Test
    void testElServicioNoRespondeCabecerasCors() throws Exception {
        // El navegador solo habla con el gateway, que es quien gestiona CORS.
        // Con MockMvc: el cliente HTTP del JDK que usa TestRestTemplate descarta la cabecera Origin
        mockMvc.perform(post("/validate").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("Origin", "http://sitio-ajeno.example"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
