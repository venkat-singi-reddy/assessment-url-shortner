package com.assessment.orchestrator.agent;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.InternalServerException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.helpers.BetaMessageAccumulator;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.anthropic.models.beta.messages.StructuredMessageCreateParams;
import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.CodebaseReport;
import com.assessment.orchestrator.agent.Artifacts.Design;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.Json;
import com.assessment.orchestrator.engine.StageContext;
import com.assessment.orchestrator.engine.StageContext.Feedback;
import com.assessment.orchestrator.engine.TransientFailure;
import com.assessment.orchestrator.governance.ChangePolicy;

/**
 * Asks Claude for the change. The model only proposes text: it has no tools, and its answer passes
 * the same gates, tests, policy review and approvals as any other author's.
 */
public final class ClaudeAuthor implements Agent {

    static final String MODEL = "claude-opus-5-6";
    private static final String SYSTEM = """
            You are a senior Java engineer working on one task of a larger change to a Spring Boot service.
            Other agents write the other tasks at the same time from the same design, so follow the design's
            names and API exactly. Return complete new files, and edits whose "find" text occurs exactly once
            in the current file. Write only below the allowed paths. Do not add dependencies.""";

    private final Task task;
    private final SourceTree source;
    private final AnthropicClient client;

    public ClaudeAuthor(Task task, SourceTree source, AnthropicClient client) {
        this.task = task;
        this.source = source;
        this.client = client;
    }

    @Override
    public String name() {
        return "claude-author";
    }

    @Override
    public ChangeSet execute(StageContext context) {
        StructuredMessageCreateParams<ChangeSet> params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(64_000L)
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .system(SYSTEM)
                .outputConfig(ChangeSet.class, BetaOutputConfig.Effort.HIGH)
                .addUserMessage(prompt(context))
                .build();
        BetaMessageAccumulator answer = BetaMessageAccumulator.create();
        try (StreamResponse<BetaRawMessageStreamEvent> stream = client.beta().messages().createStreaming(params)) {
            stream.stream().forEach(answer::accumulate);
        } catch (RateLimitException | InternalServerException | AnthropicIoException e) {
            throw new TransientFailure("Claude is not reachable: " + e.getMessage(), e);
        }
        var message = answer.message(ChangeSet.class);
        BetaStopReason stop = message.stopReason().orElse(null);
        if (!BetaStopReason.END_TURN.equals(stop)) {
            throw new IllegalStateException("Claude returned no usable change: " + stop);
        }
        return message.content().stream().flatMap(block -> block.text().stream())
                .reduce((earlier, last) -> last)
                .orElseThrow(() -> new IllegalStateException("Claude returned an empty answer")).text();
    }

    String prompt(StageContext context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("<requirement>\n").append(context.requirement()).append("\n</requirement>\n")
                .append("<plan>\n").append(Json.write(context.output(StageIds.WORK_PLAN, WorkPlan.class)))
                .append("\n</plan>\n<design>\n").append(Json.write(context.output(StageIds.DESIGN, Design.class)))
                .append("\n</design>\n");
        for (var impact : context.output(StageIds.CODEBASE, CodebaseReport.class).impacts()) {
            prompt.append("<file path=\"").append(impact.path()).append("\">\n")
                    .append(source.read(impact.path())).append("\n</file>\n");
        }
        for (Feedback feedback : context.feedback()) {
            prompt.append("<problem_in_previous_version from=\"").append(feedback.fromStage()).append("\">\n")
                    .append(feedback.message()).append("\n</problem_in_previous_version>\n");
        }
        return prompt.append("Your task: ").append(task.title()).append(". Your role: ").append(task.role())
                .append(". Allowed paths: ").append(String.join(", ", ChangePolicy.allowedPaths(task.role())))
                .append('.').toString();
    }
}
