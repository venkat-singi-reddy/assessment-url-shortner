package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.CodebaseReport;
import com.assessment.orchestrator.agent.Artifacts.Component;
import com.assessment.orchestrator.agent.Artifacts.Impact;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.StageContext;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the Java sources, builds a map of which component uses which, and follows it from the
 * starting points to find what a change can affect.
 */
public final class CodebaseAnalyst implements Agent {

    private static final Pattern WORD = Pattern.compile("\\b[A-Z][A-Za-z0-9]+\\b");
    private static final Pattern MAPPING =
            Pattern.compile("@(Get|Post|Put|Patch|Delete|Request)Mapping(?:\\(\\s*(?:value\\s*=\\s*)?\"([^\"]*)\")?");
    /** Marker in the source text and the role it stands for; the first match wins. */
    private static final List<Map.Entry<String, String>> ROLES = List.of(
            Map.entry("@RestControllerAdvice", "error handler"), Map.entry("@RestController", "REST controller"),
            Map.entry("@Service", "service"), Map.entry("@Entity", "entity"),
            Map.entry("extends JpaRepository", "repository"), Map.entry("@Configuration", "configuration"),
            Map.entry("@Component", "component"));

    private final SourceTree source;

    public CodebaseAnalyst(SourceTree source) {
        this.source = source;
    }

    @Override
    public String name() {
        return "codebase-analyst";
    }

    @Override
    public CodebaseReport execute(StageContext context) {
        Map<String, String> paths = new TreeMap<>();
        Map<String, String> code = new TreeMap<>();
        source.forEachFile(file -> {
            String path = source.relative(file);
            if (path.startsWith("src/main/java/") && path.endsWith(".java")) {
                String name = file.getFileName().toString().replace(".java", "");
                paths.put(name, path);
                code.put(name, Files.readString(file));
            }
        });

        List<Component> components = new ArrayList<>();
        Set<String> endpoints = new TreeSet<>();
        code.forEach((name, text) -> {
            components.add(new Component(name, paths.get(name), roleOf(text), usedBy(name, text, code.keySet())));
            endpoints.addAll(endpointsOf(text));
        });
        return new CodebaseReport(code.size(), components, List.copyOf(endpoints),
                impacts(startingPoints(context, code), components));
    }

    private static Set<String> startingPoints(StageContext context, Map<String, String> code) {
        Set<String> starts = new TreeSet<>();
        PlaybookChoice.of(context).ifPresentOrElse(
                playbook -> starts.addAll(playbook.startingPoints()),
                () -> code.keySet().stream()
                        .filter(name -> mentions(context.requirement(), name)).forEach(starts::add));
        starts.retainAll(code.keySet());
        return starts;
    }

    /** True when a word of the requirement occurs in the class name, such as "click" in ClickRecorder. */
    private static boolean mentions(String requirement, String className) {
        for (String word : requirement.toLowerCase().split("[^a-z]+")) {
            String singular = word.endsWith("s") ? word.substring(0, word.length() - 1) : word;
            if (singular.length() >= 4 && className.toLowerCase().contains(singular)) {
                return true;
            }
        }
        return false;
    }

    private static List<Impact> impacts(Set<String> starts, List<Component> components) {
        List<Impact> impacts = new ArrayList<>();
        for (Component component : components) {
            if (starts.contains(component.name())) {
                impacts.add(new Impact(component.name(), component.path(), "changed or used directly"));
            } else {
                component.uses().stream().filter(starts::contains).findFirst().ifPresent(start ->
                        impacts.add(new Impact(component.name(), component.path(), "depends on " + start)));
            }
        }
        return impacts;
    }

    private static List<String> usedBy(String name, String text, Set<String> known) {
        Set<String> used = new TreeSet<>();
        Matcher words = WORD.matcher(text);
        while (words.find()) {
            if (known.contains(words.group()) && !words.group().equals(name)) {
                used.add(words.group());
            }
        }
        return List.copyOf(used);
    }

    private static String roleOf(String text) {
        return ROLES.stream().filter(role -> text.contains(role.getKey()))
                .map(Map.Entry::getValue).findFirst().orElse("class");
    }

    private static List<String> endpointsOf(String text) {
        List<String> endpoints = new ArrayList<>();
        String prefix = "";
        Matcher mapping = MAPPING.matcher(text);
        while (mapping.find()) {
            String path = mapping.group(2) == null ? "" : mapping.group(2);
            if (mapping.group(1).equals("Request")) {
                prefix = path;
            } else {
                endpoints.add(mapping.group(1).toUpperCase() + " " + prefix + path);
            }
        }
        return endpoints;
    }
}
