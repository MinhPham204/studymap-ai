package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.service.credit.AiCreditGate;
import com.techmap.aiservice.service.credit.AiCreditOperation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Lets the UI show what an AI task costs before it runs. Values come from the same table the debit uses. */
@RestController
@RequestMapping("/credits")
public class AiCreditCostController {
    public record CostTable(boolean enabled, Map<String, Long> costs, long knowledgeCheckPerItem) {}

    private final AiCreditGate gate;

    public AiCreditCostController(AiCreditGate gate) {
        this.gate = gate;
    }

    /** costs maps an operation key to its base price; knowledge-check adds knowledgeCheckPerItem per requested item. */
    @GetMapping("/costs")
    public ApiResponse<CostTable> costs() {
        Map<String, Long> costs = new LinkedHashMap<>();
        for (AiCreditOperation operation : AiCreditOperation.values()) {
            costs.put(operation.key(), gate.cost(operation, 0));
        }
        long perItem = gate.cost(AiCreditOperation.KNOWLEDGE_CHECK, 1) - gate.cost(AiCreditOperation.KNOWLEDGE_CHECK, 0);
        return ApiResponse.<CostTable>builder().result(new CostTable(gate.enabled(), costs, perItem)).build();
    }
}
