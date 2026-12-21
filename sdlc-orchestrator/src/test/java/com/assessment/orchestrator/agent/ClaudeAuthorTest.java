package com.assessment.orchestrator.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.CodebaseReport;
import com.assessment.orchestrator.agent.Artifacts.Design;
import com.assessment.orchestrator.agent.Artifacts.Impact;
import com.assessment.orchestrator.agent.Artifacts.NewFile;
import com.assessment.orchestrator.agent.Artifacts.Role;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.engine.Json;
import com.assessment.orchestrator.engine.StageContext;
import com.assessment.orchestrator.engine.StageContext.Feedback;
import com.assessment.orchestrator.engine.TransientFailure;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Uses the real SDK against a local server that answers like the API. No key and no cost. */
class ClaudeAuthorTest {

    @TempDir
    Path project;
    private HttpServer server;
    private int status = 200;
    private String stopReason = "end_turn";
    private JsonNode request;

    @BeforeEach
    void startServer() throws IOException {
        Files.writeString(project.resolve("A.java"), "class A {}");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            request = Json.MAPPER.readTree(exchange.getRequestBody());
            byte[] body = (status == 200 ? stream() : "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"x\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", status == 200 ? "text/event-stream" : "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void returnsTheProposedChange() {
        ChangeSet change = author().execute(context());

        assertThat(change.newFiles()).containsExactly(new NewFile("src/main/java/B.java", "class B {}"));
        assertThat(request.path("model").asText()).isEqualTo("claude-opus-5-6");
        assertThat(request.path("messages").toString())
                .contains("Add B").contains("class A {}").contains("the test failed").contains("src/main/java/");
    }

    @Test
    void refusesAnIncompleteAnswer() {
        stopReason = "max_tokens";

        assertThatThrownBy(() -> author().execute(context())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reportsAnOutageAsTransient() {
        status = 500;

        assertThatThrownBy(() -> author().execute(context())).isInstanceOf(TransientFailure.class);
    }

    private ClaudeAuthor author() {
        return new ClaudeAuthor(new Task("b", Role.IMPLEMENT, "Add B", List.of()), new SourceTree(project),
                AnthropicOkHttpClient.builder().apiKey("test").maxRetries(0)
                        .baseUrl("http://localhost:" + server.getAddress().getPort()).build());
    }

    private static StageContext context() {
        return new StageContext("task:b", "We need B", Map.of(
                StageIds.WORK_PLAN, Json.tree(new WorkPlan(null, "B", List.of(), List.of(), List.of(), List.of())),
                StageIds.DESIGN, Json.tree(new Design("B", List.of(), List.of(), List.of(), List.of())),
                StageIds.CODEBASE, Json.tree(new CodebaseReport(1, List.of(), List.of(),
                        List.of(new Impact("A", "A.java", "used"))))),
                List.of(new Feedback(StageIds.TESTS, "the test failed")));
    }

    private String stream() {
        String answer = Json.write(Json.write(new ChangeSet("because",
                List.of(new NewFile("src/main/java/B.java", "class B {}")), List.of())));
        return event("message_start", """
                {"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-6","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}}""")
                + event("content_block_start", """
                {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""")
                + event("content_block_delta",
                "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":" + answer + "}}")
                + event("content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}")
                + event("message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"" + stopReason
                + "\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":5}}")
                + event("message_stop", "{\"type\":\"message_stop\"}");
    }

    private static String event(String name, String data) {
        return "event: " + name + "\ndata: " + data + "\n\n";
    }
}
