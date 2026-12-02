package com.techmap.aiservice.controller;

import com.techmap.aiservice.service.credit.AiCreditGate;
import com.techmap.aiservice.service.credit.AiCreditOperation;
import com.techmap.aiservice.service.credit.AiCreditProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AiCreditCostControllerTest {
    private final AiCreditProperties properties = new AiCreditProperties();
    private final AiCreditGate gate = new AiCreditGate(null, null, null, properties);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AiCreditCostController(gate)).build();

    @Test
    void publishesTheSameCostsTheDebitUses() throws Exception {
        properties.getCost().setRoadmapGenerate(12);
        properties.getCost().setKnowledgeCheck(4);
        properties.getCost().setKnowledgeCheckPerItem(2);

        mvc.perform(get("/credits/costs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.enabled").value(true))
                .andExpect(jsonPath("$.result.costs['roadmap-generate']").value(12))
                .andExpect(jsonPath("$.result.costs['knowledge-check']").value(4))
                .andExpect(jsonPath("$.result.knowledgeCheckPerItem").value(2));

        // What the UI shows must equal what would be debited.
        org.assertj.core.api.Assertions.assertThat(gate.cost(AiCreditOperation.ROADMAP_GENERATE, 0)).isEqualTo(12);
        org.assertj.core.api.Assertions.assertThat(gate.cost(AiCreditOperation.KNOWLEDGE_CHECK, 3)).isEqualTo(10);
    }

    @Test
    void reportsMeteringAsOffWhenDisabled() throws Exception {
        properties.setEnabled(false);

        mvc.perform(get("/credits/costs")).andExpect(jsonPath("$.result.enabled").value(false));
    }
}
