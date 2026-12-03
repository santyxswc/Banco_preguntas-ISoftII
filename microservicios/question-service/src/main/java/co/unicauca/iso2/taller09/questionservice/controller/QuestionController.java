package co.unicauca.iso2.taller09.questionservice.controller;

import co.unicauca.iso2.taller09.common.constants.IdentityHeaders;
import co.unicauca.iso2.taller09.common.dto.CreateQuestionRequest;
import co.unicauca.iso2.taller09.common.dto.CreateQuestionResponse;
import co.unicauca.iso2.taller09.common.dto.OperationResultDTO;
import co.unicauca.iso2.taller09.common.dto.QuestionDTO;
import co.unicauca.iso2.taller09.common.enums.QuestionStatus;
import co.unicauca.iso2.taller09.common.security.RequestIdentity;
import co.unicauca.iso2.taller09.questionservice.application.QuestionAuthoringFacade;
import co.unicauca.iso2.taller09.questionservice.client.LifecycleClient;
import co.unicauca.iso2.taller09.questionservice.domain.PageResult;
import co.unicauca.iso2.taller09.questionservice.domain.Question;
import co.unicauca.iso2.taller09.questionservice.domain.QuestionException;
import co.unicauca.iso2.taller09.questionservice.domain.QuestionFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * API REST del contexto de Autoría (HU-01, HU-02 y HU-03). Expuesta por el API Gateway
 * en {@code /api/v1/preguntas}. Solo traduce HTTP; la lógica está en {@link QuestionAuthoringFacade}.
 * <p>
 * No declara CORS: el navegador nunca llega a este servicio, solo al gateway, que es quien lo gestiona.
 * La identidad llega en las cabeceras {@code X-User-*} que fija el gateway; una petición sin ellas
 * es una llamada interna entre servicios.
 */
@RestController
@RequestMapping("/questions")
@Tag(name = "Preguntas", description = "Creación, edición, listado paginado y envío a revisión de preguntas")
public class QuestionController {

    /** Los operationId son UUID generados por el servicio; se acota el formato antes de usarlos. */
    private static final Pattern OPERATION_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private final QuestionAuthoringFacade facade;
    private final LifecycleClient lifecycleClient;

    public QuestionController(QuestionAuthoringFacade facade, LifecycleClient lifecycleClient) {
        this.facade = facade;
        this.lifecycleClient = lifecycleClient;
    }

    @PostMapping
    @Operation(summary = "Crear pregunta (HU-01)",
            description = "Valida síncronamente con validation-service. Si es válida la guarda en DRAFT (201); si no, responde 400 con la lista de errores. "
                    + "El autor es siempre el usuario autenticado: el authorId del cuerpo solo se usa en llamadas internas sin identidad.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Pregunta validada y creada en DRAFT",
                    content = @Content(schema = @Schema(implementation = CreateQuestionResponse.class))),
            @ApiResponse(responseCode = "400", description = "Error de validación estructural", content = @Content),
            @ApiResponse(responseCode = "503", description = "validation-service no responde", content = @Content)
    })
    public ResponseEntity<CreateQuestionResponse> createQuestion(
            @RequestBody CreateQuestionRequest request,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) Long userId) {
        Question saved = facade.create(request, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(new CreateQuestionResponse(
                saved.getId(), saved.getStatus().name(), "Pregunta validada y persistida exitosamente en estado DRAFT"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Editar pregunta (HU-03)",
            description = "Solo el autor puede editar, y solo si la pregunta está en DRAFT o REJECTED según lifecycle-service.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Pregunta actualizada",
                    content = @Content(schema = @Schema(implementation = QuestionDTO.class))),
            @ApiResponse(responseCode = "400", description = "Error de validación estructural", content = @Content),
            @ApiResponse(responseCode = "403", description = "Quien edita no es el autor", content = @Content),
            @ApiResponse(responseCode = "404", description = "La pregunta no existe", content = @Content),
            @ApiResponse(responseCode = "409", description = "La pregunta no está en un estado editable", content = @Content)
    })
    public ResponseEntity<QuestionDTO> updateQuestion(@PathVariable Long id,
                                                      @RequestParam(required = false) Long requestedBy,
                                                      @RequestHeader(value = IdentityHeaders.USER_ID, required = false) Long userId,
                                                      @RequestBody CreateQuestionRequest request) {
        facade.update(id, request, userId != null ? userId : requestedBy);
        return ResponseEntity.ok(facade.findById(id));
    }

    @PostMapping("/{id}/submit-review")
    @Operation(summary = "Enviar pregunta a revisión de forma asíncrona (HU-02)",
            description = "Publica SubmitQuestionForReview en RabbitMQ hacia lifecycle-service y responde 202 con un operationId.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "Solicitud aceptada para procesamiento asíncrono"),
            @ApiResponse(responseCode = "403", description = "Quien envía no es el autor", content = @Content),
            @ApiResponse(responseCode = "404", description = "La pregunta no existe", content = @Content),
            @ApiResponse(responseCode = "503", description = "RabbitMQ no disponible", content = @Content)
    })
    public ResponseEntity<Map<String, Object>> submitForReview(@PathVariable Long id,
                                                               @RequestParam(required = false) Long requestedBy,
                                                               @RequestHeader(value = IdentityHeaders.USER_ID, required = false) Long userId) {
        String operationId = facade.submitForReview(id, userId != null ? userId : requestedBy);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "operationId", operationId,
                "questionId", id,
                "status", "PENDING",
                "message", "Solicitud de envío a revisión aceptada para procesamiento asíncrono"));
    }

    @GetMapping("/operations/{operationId}")
    @Operation(summary = "Consultar el resultado de una operación asíncrona",
            description = "Permite saber si lifecycle-service completó o rechazó el envío a revisión. "
                    + "Solo la consultan el autor de la pregunta o un administrador.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Estado de la operación",
                    content = @Content(schema = @Schema(implementation = OperationResultDTO.class))),
            @ApiResponse(responseCode = "400", description = "Identificador de operación mal formado", content = @Content),
            @ApiResponse(responseCode = "403", description = "La operación es de una pregunta ajena", content = @Content),
            @ApiResponse(responseCode = "404", description = "Operación aún no registrada o inexistente", content = @Content)
    })
    public ResponseEntity<?> checkOperationStatus(
            @PathVariable String operationId,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) Long userId,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) String roles) {
        if (!OPERATION_ID.matcher(operationId).matches()) {
            throw QuestionException.badRequest("El identificador de la operación no es válido");
        }
        Optional<OperationResultDTO> operation = lifecycleClient.operation(operationId);
        if (operation.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Operación no encontrada", "operationId", operationId));
        }
        // Autorización por dato: la operación pertenece a la pregunta sobre la que se lanzó
        facade.requireOwnerOf(operation.get().getQuestionId(), RequestIdentity.of(userId, roles));
        return ResponseEntity.ok(operation.get());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Obtener el detalle de una pregunta con su estado actual y color",
            description = "Incluye la respuesta correcta y la justificación, por eso solo lo leen el autor de la "
                    + "pregunta, un administrador o un revisor.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Pregunta encontrada",
                    content = @Content(schema = @Schema(implementation = QuestionDTO.class))),
            @ApiResponse(responseCode = "403", description = "Quien consulta no es el autor, un administrador ni un revisor", content = @Content),
            @ApiResponse(responseCode = "404", description = "La pregunta no existe", content = @Content)
    })
    public ResponseEntity<QuestionDTO> getById(
            @PathVariable Long id,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) Long userId,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) String roles) {
        return ResponseEntity.ok(facade.findById(id, RequestIdentity.of(userId, roles)));
    }

    @GetMapping
    @Operation(summary = "Listar preguntas con filtros y paginación (HU-03)",
            description = "Todos los filtros son opcionales. El estado y su color se consultan en lifecycle-service. "
                    + "Un autor solo ve sus propias preguntas; el administrador puede listar las de cualquier autor.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Página de preguntas"),
            @ApiResponse(responseCode = "400", description = "Parámetros de paginación o de estado inválidos", content = @Content)
    })
    public ResponseEntity<PageResult<QuestionDTO>> search(
            @Parameter(description = "Autor de las preguntas (el autor ve las suyas)") @RequestParam(required = false) Long authorId,
            @Parameter(description = "DRAFT, PENDING_REVIEW, IN_REVIEW, APPROVED, REJECTED o PUBLISHED") @RequestParam(required = false) QuestionStatus status,
            @RequestParam(required = false) String competency,
            @RequestParam(required = false) String topic,
            @Parameter(description = "BAJO, MEDIO o ALTO") @RequestParam(required = false) String difficulty,
            @Parameter(description = "Texto a buscar en contexto, enunciado, tema y subtema") @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) Long userId,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) String roles) {
        // Autorización por dato: solo el administrador lista preguntas de otros autores
        Long visibleAuthor = RequestIdentity.of(userId, roles).ownerFilter(authorId);
        QuestionFilter filter = new QuestionFilter(visibleAuthor, status, competency, topic, difficulty, keyword);
        return ResponseEntity.ok(facade.search(filter, page, size));
    }

    @GetMapping("/catalog")
    @Operation(summary = "Catálogos para formularios: competencias, niveles y estados con su color (HU-02)")
    public ResponseEntity<Map<String, Object>> catalog() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("competencies", List.of("Diseño de software", "Ingeniería de requisitos", "Bases de datos",
                "Programación", "Redes y comunicaciones", "Gestión de proyectos"));
        body.put("difficulties", List.of("BAJO", "MEDIO", "ALTO"));
        body.put("states", Arrays.stream(QuestionStatus.values())
                .map(s -> Map.of("code", s.name(), "label", s.label(), "color", s.color(), "editable", s.isEditable()))
                .toList());
        return ResponseEntity.ok(body);
    }
}
