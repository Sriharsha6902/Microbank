package microbank.fraud_service.controller;

import lombok.RequiredArgsConstructor;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.fraud_service.service.FraudDetectionService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/fraud")
@RequiredArgsConstructor
public class FraudController {
    private final FraudDetectionService fraudService;

    @GetMapping("/alerts")
    public ResponseEntity<List<FraudAlertEvent>> flaggedAlerts() {
        return ResponseEntity.ok(fraudService.getFlaggedAlerts());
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
}
