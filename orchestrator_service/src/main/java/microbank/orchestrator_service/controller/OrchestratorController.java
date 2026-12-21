package microbank.orchestrator_service.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import microbank.orchestrator_service.dto.SagaResponse;
import microbank.orchestrator_service.dto.SagaStatus;
import microbank.orchestrator_service.dto.TransferSagaRequest;
import microbank.orchestrator_service.service.TransferSagaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/saga")
@RequiredArgsConstructor
public class OrchestratorController {
    private final TransferSagaService sagaService;

    @PostMapping(value = "/transfer", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SagaResponse> transfer(@Valid @RequestBody TransferSagaRequest request) {
        SagaResponse response = sagaService.executeTransfer(request);
        HttpStatus status = response.status() == SagaStatus.COMPLETED ? HttpStatus.OK : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping(value = "/{sagaId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SagaResponse> getSaga(@PathVariable String sagaId) {
        return ResponseEntity.ok(sagaService.getSaga(sagaId));
    }
}
