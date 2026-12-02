package com.techmap.aiservice.repository;

import com.techmap.aiservice.entity.AiCreditCharge;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface AiCreditChargeRepository extends MongoRepository<AiCreditCharge, String> {
    Optional<AiCreditCharge> findByReferenceId(String referenceId);
}
