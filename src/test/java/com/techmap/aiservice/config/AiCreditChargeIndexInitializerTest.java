package com.techmap.aiservice.config;

import com.techmap.aiservice.entity.AiCreditCharge;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexDefinition;
import org.springframework.data.mongodb.core.index.IndexOperations;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiCreditChargeIndexInitializerTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final IndexOperations indexes = mock(IndexOperations.class);

    @Test
    void createsTheUniqueReferenceIndexThatStopsAReusedKeyBecomingAFreeRun() {
        when(mongo.indexOps(AiCreditCharge.class)).thenReturn(indexes);

        new AiCreditChargeIndexInitializer(mongo).run(null);

        var created = ArgumentCaptor.forClass(IndexDefinition.class);
        verify(indexes, times(3)).ensureIndex(created.capture());
        List<IndexDefinition> all = created.getAllValues();
        var reference = all.stream().filter(i -> i.getIndexKeys().containsKey("referenceId")).findFirst().orElseThrow();
        assertThat(reference.getIndexOptions().get("unique")).isEqualTo(true);
        assertThat(all).anyMatch(i -> i.getIndexKeys().containsKey("status") && i.getIndexKeys().containsKey("nextRefundAt"));
    }

    @Test
    void failsStartupInsteadOfRunningWithoutTheUniquenessGuarantee() {
        when(mongo.indexOps(AiCreditCharge.class)).thenReturn(indexes);
        when(indexes.ensureIndex(any())).thenThrow(new IllegalStateException("duplicate key"));

        assertThatThrownBy(() -> new AiCreditChargeIndexInitializer(mongo).run(null))
                .isInstanceOf(IllegalStateException.class);
    }
}
