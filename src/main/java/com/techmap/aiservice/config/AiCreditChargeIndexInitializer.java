package com.techmap.aiservice.config;

import com.techmap.aiservice.entity.AiCreditCharge;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

/**
 * This service does not turn on Mongo auto-index-creation, so the indexes declared on {@link AiCreditCharge} would
 * never exist. The unique reference index is what stops a reused request key from becoming a free AI run, so it is
 * created explicitly and a failure stops startup rather than silently dropping that guarantee.
 */
@Component
public class AiCreditChargeIndexInitializer implements ApplicationRunner {
    private final MongoTemplate mongo;

    public AiCreditChargeIndexInitializer(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        var indexes = mongo.indexOps(AiCreditCharge.class);
        indexes.ensureIndex(new Index().on("referenceId", Sort.Direction.ASC).unique().named("referenceId_1"));
        indexes.ensureIndex(new Index().on("userId", Sort.Direction.ASC).named("userId_1"));
        indexes.ensureIndex(new Index().on("status", Sort.Direction.ASC).on("nextRefundAt", Sort.Direction.ASC)
                .named("status_next_refund_idx"));
    }
}
