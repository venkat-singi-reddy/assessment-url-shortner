package com.assessment.orchestrator.engine;

/**
 * One unit of automated work. An agent reads its context and returns an artifact; it never changes
 * run state, so it can be retried or discarded safely.
 */
public interface Agent {

    String name();

    Object execute(StageContext context) throws Exception;

    static Agent of(String name, Body body) {
        return new Agent() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Object execute(StageContext context) throws Exception {
                return body.execute(context);
            }
        };
    }

    @FunctionalInterface
    interface Body {
        Object execute(StageContext context) throws Exception;
    }
}
