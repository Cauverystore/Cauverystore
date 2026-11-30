package com.cauverystore.controller;

import com.cauverystore.entities.Refund;
import com.cauverystore.repository.RefundRepository;
import com.cauverystore.service.AuditService;
import com.cauverystore.service.AuthorizationService;
import com.cauverystore.service.PaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/refunds")
@PreAuthorize("hasAnyRole('ADMIN', 'EXECUTIVE', 'SUPER_ADMIN')")
public class AdminRefundController {

    private final RefundRepository refundRepo;
    private final PaymentService paymentService;
    private final AuditService auditService;
    private final AuthorizationService authorizationService;

    public AdminRefundController(RefundRepository refundRepo, PaymentService paymentService,
                                 AuditService auditService, AuthorizationService authorizationService) {
        this.refundRepo = refundRepo;
        this.paymentService = paymentService;
        this.auditService = auditService;
        this.authorizationService = authorizationService;
    }

    @GetMapping
    public ResponseEntity<?> getAllRefunds(@RequestParam(required = false) String status) {
        var refunds = refundRepo.findAll();
        if (status != null && !status.isBlank()) {
            refunds = refunds.stream().filter(r -> status.equalsIgnoreCase(r.getStatus())).toList();
        }
        return ResponseEntity.ok(refunds);
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<?> updateRefundStatus(@PathVariable Long id, @RequestBody Map<String, String> body) {
        Refund refund = refundRepo.findById(id).orElse(null);
        if (refund == null) return ResponseEntity.badRequest().body(Map.of("error", "Refund not found"));
        refund.setStatus(body.get("status"));
        refundRepo.save(refund);
        return ResponseEntity.ok(Map.of("message", "Refund status updated"));
    }

    /** Sends a failed refund again. Real money, so store admins only, and recorded in the audit log. */
    @PostMapping("/{id}/retry")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<?> retry(@PathVariable Long id) {
        try {
            Refund refund = paymentService.retryFailedRefund(id);
            auditService.log(authorizationService.getCurrentUserId(), authorizationService.getCurrentUserEmail(),
                    "REFUND_RETRIED", "Refund", id, "Refund of Rs " + refund.getAmount() + " for order #"
                            + refund.getOrderId() + " tried again: " + refund.getStatus(), null);
            return ResponseEntity.ok(refund);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
