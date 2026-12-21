package microbank.fraud_service.controller;

import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.fraud_service.service.FraudDetectionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/fraud")
@RequiredArgsConstructor
public class FraudController {
    private final FraudDetectionService fraudService;

    public record FeedbackRequest(@NotBlank String transactionId, boolean confirmedFraud) {
    }

    @GetMapping("/alerts")
    public ResponseEntity<Page<FraudAlertEvent>> flaggedAlerts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return ResponseEntity.ok(fraudService.getFlaggedAlertsPaged(PageRequest.of(Math.max(page, 0), safeSize)));
    }

    @GetMapping("/alerts/{transactionId}")
    public ResponseEntity<FraudAlertEvent> alertByTransaction(@PathVariable String transactionId) {
        FraudAlertEvent alert = fraudService.getAlertByTransaction(transactionId);
        return alert == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(alert);
    }

    @PostMapping("/evaluate")
    public ResponseEntity<FraudAlertEvent> evaluate(@RequestBody TransactionCompletedEvent event) {
        return ResponseEntity.ok(fraudService.evaluate(event));
    }

    @PostMapping("/feedback")
    public ResponseEntity<Map<String, Object>> feedback(@RequestBody FeedbackRequest req) {
        return ResponseEntity.ok(fraudService.submitFeedback(req.transactionId(), req.confirmedFraud()));
    }

    @GetMapping("/model")
    public ResponseEntity<Map<String, Object>> model() {
        return ResponseEntity.ok(fraudService.getModelSnapshot());
    }
}
