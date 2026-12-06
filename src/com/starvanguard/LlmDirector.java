package com.starvanguard;

import com.starvanguard.GameModels.Formation;
import com.starvanguard.GameModels.RunTelemetry;
import com.starvanguard.GameModels.WaveDirective;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asynchronous LLM director that adapts alien wave formations, difficulty,
 * Alien Overlord transmissions, and post-game tactical debriefs.
 *
 * Supports Gemini (GEMINI_API_KEY), OpenAI-compatible (OPENAI_API_KEY),
 * and local Ollama (OLLAMA_MODEL or LLM_PROVIDER=ollama) with zero external
 * dependencies, plus a deterministic adaptive fallback when offline.
 */
public final class LlmDirector {

    public enum Provider {
        GEMINI("GEMINI"),
        OPENAI("OPENAI"),
        OLLAMA("OLLAMA"),
        LOCAL("LOCAL-AI");

        public final String tag;

        Provider(String tag) {
            this.tag = tag;
        }
    }

    private final Duration requestTimeout;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .build();

    private final Provider provider;
    private final String apiKey;
    private final String model;
    private final String endpoint;
    private final String wavePromptTemplate;
    private final String debriefPromptTemplate;

    public LlmDirector() {
        Properties config = loadConfig();
        int timeoutSec = parseInt(config.getProperty("llm.timeoutSeconds"), 6);
        this.requestTimeout = Duration.ofSeconds(Math.max(2, timeoutSec));
        this.wavePromptTemplate = loadPromptTemplate(
                "/prompts/wave_director.txt",
                Path.of("resources", "prompts", "wave_director.txt"),
                "You are the Alien Overlord & Adaptive Arcade Director for Star Vanguard (wave {{wave}}). "
                        + "Player stats: score={{score}}, lives={{lives}}, accuracy={{accuracy}}%, hitsTaken={{hitsTaken}}, destroyed={{destroyed}}. "
                        + "If player accuracy is high and hitsTaken is low, escalate speed and aggression; if struggling, ease slightly. "
                        + "Return ONLY JSON with keys: \"formation\" (one of CLASSIC, V_WING, DIAMOND, FORTRESS), "
                        + "\"speedMultiplier\" (number 0.85 to 1.75), \"aggressionMultiplier\" (number 0.80 to 1.80), "
                        + "\"taunt\" (short alien commander transmission <= 65 chars)."
        );
        this.debriefPromptTemplate = loadPromptTemplate(
                "/prompts/tactical_debrief.txt",
                Path.of("resources", "prompts", "tactical_debrief.txt"),
                "You are a concise arcade tactical AI debriefing a space-shooter pilot after Game Over. "
                        + "Stats: Wave {{wave}}, Score {{score}}, Best {{best}}, Accuracy {{accuracy}}%, Hits Taken {{hitsTaken}}, Aliens Destroyed {{destroyed}}. "
                        + "Write ONE punchy sentence (max 18 words) praising a strength or giving a dodging/aiming tip."
        );

        String explicit = env("LLM_PROVIDER");
        String geminiKey = env("GEMINI_API_KEY");
        String openaiKey = env("OPENAI_API_KEY");
        String ollamaModel = env("OLLAMA_MODEL");

        if ("ollama".equalsIgnoreCase(explicit) || (!ollamaModel.isEmpty() && geminiKey.isEmpty() && openaiKey.isEmpty())) {
            this.provider = Provider.OLLAMA;
            this.apiKey = "";
            this.model = !ollamaModel.isEmpty() ? ollamaModel : orDefault(env("LLM_MODEL"), config.getProperty("llm.defaultOllamaModel", "llama3.2"));
            String host = orDefault(env("OLLAMA_HOST"), "http://localhost:11434");
            this.endpoint = host.replaceAll("/+$", "") + "/api/chat";
        } else if (!geminiKey.isEmpty() && !"openai".equalsIgnoreCase(explicit)) {
            this.provider = Provider.GEMINI;
            this.apiKey = geminiKey;
            this.model = orDefault(env("LLM_MODEL"), config.getProperty("llm.defaultGeminiModel", "gemini-2.5-flash"));
            this.endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + this.model + ":generateContent?key=" + this.apiKey;
        } else if (!openaiKey.isEmpty()) {
            this.provider = Provider.OPENAI;
            this.apiKey = openaiKey;
            this.model = orDefault(env("LLM_MODEL"), config.getProperty("llm.defaultOpenAiModel", "gpt-4o-mini"));
            this.endpoint = orDefault(env("LLM_BASE_URL"), "https://api.openai.com/v1/chat/completions");
        } else {
            this.provider = Provider.LOCAL;
            this.apiKey = "";
            this.model = "heuristic";
            this.endpoint = "";
        }
    }

    public Provider getProvider() {
        return provider;
    }

    public String getStatusLabel() {
        return provider == Provider.LOCAL
                ? "LLM: Offline Fallback (set GEMINI_API_KEY, OPENAI_API_KEY, or OLLAMA_MODEL)"
                : "LLM: " + provider.tag + " (" + model + ")";
    }

    public CompletableFuture<WaveDirective> planNextWave(RunTelemetry telemetry) {
        if (provider == Provider.LOCAL) {
            return CompletableFuture.completedFuture(fallbackWave(telemetry));
        }

        String prompt = buildWavePrompt(telemetry);
        return callLlm(prompt, true)
                .thenApply(raw -> parseWaveDirective(raw, telemetry))
                .exceptionally(ex -> fallbackWave(telemetry));
    }

    public CompletableFuture<String> generateDebrief(RunTelemetry telemetry) {
        if (provider == Provider.LOCAL) {
            return CompletableFuture.completedFuture(fallbackDebrief(telemetry));
        }

        String prompt = fillTemplate(debriefPromptTemplate, telemetry);

        return callLlm(prompt, false)
                .thenApply(text -> {
                    String cleaned = text == null ? "" : text.replaceAll("\\s+", " ").trim();
                    if (cleaned.isEmpty()) return fallbackDebrief(telemetry);
                    return cleaned.length() > 110 ? cleaned.substring(0, 107) + "..." : cleaned;
                })
                .exceptionally(ex -> fallbackDebrief(telemetry));
    }

    private CompletableFuture<String> callLlm(String prompt, boolean expectJson) {
        try {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json");

            String body;
            if (provider == Provider.GEMINI) {
                String mime = expectJson ? ",\"generationConfig\":{\"responseMimeType\":\"application/json\",\"temperature\":0.8}" : ",\"generationConfig\":{\"temperature\":0.7}";
                body = "{\"contents\":[{\"parts\":[{\"text\":" + jsonString(prompt) + "}]}]" + mime + "}";
            } else if (provider == Provider.OPENAI) {
                reqBuilder.header("Authorization", "Bearer " + apiKey);
                String respFmt = expectJson ? ",\"response_format\":{\"type\":\"json_object\"}" : "";
                body = "{\"model\":" + jsonString(model)
                        + ",\"messages\":[{\"role\":\"user\",\"content\":" + jsonString(prompt) + "}]"
                        + ",\"temperature\":0.8" + respFmt + "}";
            } else {
                String fmt = expectJson ? ",\"format\":\"json\"" : "";
                body = "{\"model\":" + jsonString(model)
                        + ",\"messages\":[{\"role\":\"user\",\"content\":" + jsonString(prompt) + "}]"
                        + ",\"stream\":false" + fmt + "}";
            }

            HttpRequest request = reqBuilder.POST(HttpRequest.BodyPublishers.ofString(body)).build();
            return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenApply(resp -> {
                        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                            throw new RuntimeException("HTTP " + resp.statusCode());
                        }
                        return extractAssistantText(resp.body());
                    });
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private String extractAssistantText(String responseBody) {
        if (responseBody == null) return "";
        if (provider == Provider.GEMINI) {
            return extractJsonStringField(responseBody, "text");
        }
        // Both OpenAI chat/completions and Ollama /api/chat return message.content
        return extractJsonStringField(responseBody, "content");
    }

    private String buildWavePrompt(RunTelemetry t) {
        return fillTemplate(wavePromptTemplate, t);
    }

    private static String fillTemplate(String template, RunTelemetry t) {
        return template
                .replace("{{wave}}", String.valueOf(t.wave()))
                .replace("{{score}}", String.valueOf(t.score()))
                .replace("{{best}}", String.valueOf(t.bestScore()))
                .replace("{{lives}}", String.valueOf(t.livesRemaining()))
                .replace("{{accuracy}}", String.valueOf(t.accuracyPercent()))
                .replace("{{hitsTaken}}", String.valueOf(t.hitsTaken()))
                .replace("{{destroyed}}", String.valueOf(t.aliensDestroyed()));
    }

    private static Properties loadConfig() {
        Properties props = new Properties();
        try (InputStream in = LlmDirector.class.getResourceAsStream("/config.properties")) {
            if (in != null) {
                props.load(in);
                return props;
            }
        } catch (Exception ignored) {
            // Fall through to disk path
        }
        Path diskPath = Path.of("resources", "config.properties");
        if (Files.exists(diskPath)) {
            try (InputStream in = Files.newInputStream(diskPath)) {
                props.load(in);
            } catch (Exception ignored) {
                // Ignore unreadable properties
            }
        }
        return props;
    }

    private static String loadPromptTemplate(String classpathResource, Path diskFallback, String inlineFallback) {
        try (InputStream in = LlmDirector.class.getResourceAsStream(classpathResource)) {
            if (in != null) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            }
        } catch (Exception ignored) {
            // Fall through to disk path
        }
        try {
            if (Files.exists(diskFallback)) {
                return Files.readString(diskFallback, StandardCharsets.UTF_8).trim();
            }
        } catch (Exception ignored) {
            // Fall through to inline default
        }
        return inlineFallback;
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private WaveDirective parseWaveDirective(String raw, RunTelemetry telemetry) {
        if (raw == null || raw.isBlank()) {
            return fallbackWave(telemetry);
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("\\s*```$", "");
        }

        Formation formation = parseFormation(extractJsonStringField(cleaned, "formation"), telemetry.wave());
        double speed = clamp(extractJsonNumberField(cleaned, "speedMultiplier", 1.0 + (telemetry.wave() - 1) * 0.08), 0.85, 1.75);
        double aggression = clamp(extractJsonNumberField(cleaned, "aggressionMultiplier", 1.0 + (telemetry.wave() - 1) * 0.10), 0.80, 1.80);
        String taunt = extractJsonStringField(cleaned, "taunt");
        if (taunt.isBlank()) {
            taunt = fallbackTaunt(telemetry.wave());
        } else if (taunt.length() > 72) {
            taunt = taunt.substring(0, 69) + "...";
        }
        return new WaveDirective(formation, speed, aggression, taunt, provider.tag);
    }

    private static Formation parseFormation(String value, int wave) {
        if (value != null && !value.isBlank()) {
            String upper = value.trim().toUpperCase(Locale.ROOT).replace('-', '_');
            for (Formation f : Formation.values()) {
                if (f.name().equals(upper)) return f;
            }
        }
        Formation[] all = Formation.values();
        return all[(wave - 1) % all.length];
    }

    private WaveDirective fallbackWave(RunTelemetry t) {
        Formation[] order = Formation.values();
        Formation formation = order[(t.wave() - 1) % order.length];
        double skillBonus = t.accuracyPercent() >= 65 && t.hitsTaken() == 0 ? 0.12 : 0.0;
        double speed = clamp(1.0 + (t.wave() - 1) * 0.09 + skillBonus, 0.9, 1.7);
        double aggression = clamp(1.0 + (t.wave() - 1) * 0.11 + skillBonus, 0.85, 1.75);
        return new WaveDirective(formation, speed, aggression, fallbackTaunt(t.wave()), Provider.LOCAL.tag);
    }

    private static String fallbackTaunt(int wave) {
        return switch ((wave - 1) % 5) {
            case 0 -> "Vanguard detected. Deploying scout squadron.";
            case 1 -> "Impressive aim, pilot. Raiders, break formation!";
            case 2 -> "Locking plasma vectors onto your thrusters.";
            case 3 -> "Fortress grid engaged. Nowhere left to dodge!";
            default -> "All wings converge! Stop the Star Vanguard!";
        };
    }

    private static String fallbackDebrief(RunTelemetry t) {
        if (t.accuracyPercent() >= 70 && t.wave() >= 4) {
            return "Sharp shooting (" + t.accuracyPercent() + "% accuracy)! Watch the diving raiders in later waves.";
        }
        if (t.hitsTaken() >= 3 && t.wave() <= 2) {
            return "Keep moving between bunkers and weave vertically to dodge aimed plasma.";
        }
        return "Wave " + t.wave() + " reached with " + t.accuracyPercent() + "% accuracy. Chase UFOs for power-ups!";
    }

    private static String extractJsonStringField(String json, String fieldName) {
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(fieldName) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) return "";
        return unescapeJson(matcher.group(1));
    }

    private static double extractJsonNumberField(String json, String fieldName, double fallback) {
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(fieldName) + "\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) return fallback;
        try {
            return Double.parseDouble(matcher.group(1));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String unescapeJson(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case 'n' -> out.append(' ');
                    case 'r' -> {}
                    case 't' -> out.append(' ');
                    case '"' -> out.append('"');
                    case '\\' -> out.append('\\');
                    case '/' -> out.append('/');
                    default -> out.append(next);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String jsonString(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static String env(String key) {
        String val = System.getenv(key);
        return val == null ? "" : val.trim();
    }

    private static String orDefault(String val, String fallback) {
        return val.isEmpty() ? fallback : val;
    }
}
