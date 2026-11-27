package com.techmap.aiservice.service.credit;

import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import com.techmap.aiservice.dto.ApiResponse;

/**
 * Credit handling for runs of an existing roadmap generation job. Every run (the first one, a job retry, a step
 * retry) is debited under its own reference; the job remembers the latest one so a FAILED job refunds exactly that run.
 */
@Component
public class RoadmapJobCredit {
    private final AiCreditGate gate;
    private final RoadmapGenerationJobService jobService;

    public RoadmapJobCredit(AiCreditGate gate, RoadmapGenerationJobService jobService) {
        this.gate = gate;
        this.jobService = jobService;
    }

    /** Debits one more run of the job and remembers its reference. Returns null when nothing was debited. */
    public String chargeRun(String jobId, String userId) {
        String reference = gate.newReference(AiCreditOperation.ROADMAP_GENERATE, userId);
        var charge = gate.charge(userId, AiCreditOperation.ROADMAP_GENERATE, 1, reference);
        if (!charge.charged()) return null;
        try {
            jobService.setCreditReference(jobId, charge.referenceId());
        } catch (RuntimeException failure) {
            gate.refund(charge.referenceId());
            throw failure;
        }
        return charge.referenceId();
    }

    /** Returns the credit of a run that could not even be started. Safe with null. */
    public void refundRun(String reference) {
        gate.refund(reference);
    }

    /** HTTP answer for a debit that was refused. */
    public static ResponseEntity<ApiResponse<Object>> refusal(AppException refused) {
        var error = refused.getErrorCode();
        return ResponseEntity.status(error.getStatusCode()).body(ApiResponse.builder()
                .code(error.getCode()).message(error.getMessage()).build());
    }
}
