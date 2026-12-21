package com.assessment.orchestrator.agent;

public final class StageIds {

    public static final String REQUIREMENT = "requirement";
    public static final String CLARIFICATION = "clarification";
    public static final String CODEBASE = "codebase-analysis";
    public static final String WORK_PLAN = "work-plan";
    public static final String DESIGN = "design";
    public static final String DESIGN_APPROVAL = "design-approval";
    public static final String INTEGRATION = "integration";
    public static final String TESTS = "test-run";
    public static final String POLICY = "policy-review";
    public static final String READINESS = "release-readiness";
    public static final String RELEASE_APPROVAL = "release-approval";
    public static final String RELEASE = "release";

    private StageIds() {
    }

    /** Stages for the tasks of the work plan, which are only known once the plan exists. */
    public static String task(String taskId) {
        return "task:" + taskId;
    }
}
