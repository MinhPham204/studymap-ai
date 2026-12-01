package com.techmap.aiservice.service.credit;

/** Test helper: a gate with metering switched off, for tests that are not about credit. */
public final class UnmeteredGate {
    private UnmeteredGate() {}

    public static AiCreditGate create() {
        var properties = new AiCreditProperties();
        properties.setEnabled(false);
        return new AiCreditGate(null, null, null, properties);
    }
}
