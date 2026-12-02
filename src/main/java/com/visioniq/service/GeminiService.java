package com.visioniq.service;

import com.visioniq.util.JsonUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class GeminiService {

    private static final String GENERAL_GOODS = "General goods";
    private static final String GROQ_COMPLETIONS_URL = "https://api.groq.com/openai/v1/chat/completions";

    @Value("${visioniq.groq.api-key:}")
    private String visionIqGroqApiKey;

    @Value("${visioniq.groq.model:openai/gpt-oss-20b}")
    private String visionIqGroqModel;

    @Value("${visioniq.ai.api-key:}")
    private String visionIqAiApiKey;

    @Value("${visioniq.ai.model:gemini-3.5-flash-lite}")
    private String visionIqAiModel;

    @Value("${visioniq.ai.fail-fast:true}")
    private boolean failFast;

    private final RestTemplate restTemplate = createRestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    @PostConstruct
    public void validateConfiguration() {
        boolean hasGroq = visionIqGroqApiKey != null && !visionIqGroqApiKey.isBlank();
        boolean hasAiKey = visionIqAiApiKey != null && !visionIqAiApiKey.isBlank();
        if (failFast && !hasGroq && !hasAiKey) {
            throw new IllegalStateException(
                    "CONFIGURATION ERROR: Missing required dedicated environment variable VISIONIQ_GROQ_API_KEY (or VISIONIQ_AI_API_KEY). "
                            + "visionIQ fails fast when its own API key is unset and never inherits external ERL credentials."
            );
        }
    }

    private RestTemplate createRestTemplate() {
        org.springframework.http.client.SimpleClientHttpRequestFactory factory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4000);
        factory.setReadTimeout(8000);
        return new RestTemplate(factory);
    }

    public String getActiveProviderLabel() {
        String groqKey = visionIqGroqApiKey != null ? visionIqGroqApiKey.trim() : "";
        String aiKey = visionIqAiApiKey != null ? visionIqAiApiKey.trim() : "";
        if (!groqKey.isBlank() || aiKey.startsWith("gsk_")) {
            return "Groq AI";
        }
        if (!aiKey.isBlank()) {
            return "Gemini AI";
        }
        return "AI";
    }

    public String callGemini(String prompt) {
        if (prompt == null || prompt.isBlank()) return "Prompt is empty";

        String groqKey = visionIqGroqApiKey != null ? visionIqGroqApiKey.trim() : "";
        String aiKey = visionIqAiApiKey != null ? visionIqAiApiKey.trim() : "";

        if (groqKey.isBlank() && aiKey.startsWith("gsk_")) {
            groqKey = aiKey;
            aiKey = "";
        }

        if (groqKey.isBlank() && aiKey.isBlank()) {
            if (failFast) {
                throw new IllegalStateException("CONFIGURATION ERROR: VISIONIQ_GROQ_API_KEY / VISIONIQ_AI_API_KEY is missing.");
            }
            return null;
        }

        if (!groqKey.isBlank()) {
            String groqResp = invokeDedicatedGroqClient(groqKey, prompt);
            if (groqResp != null && !groqResp.isBlank()) {
                return groqResp;
            }
        }

        if (!aiKey.isBlank()) {
            return invokeDedicatedGeminiClient(aiKey, prompt);
        }

        return null;
    }

    private String invokeDedicatedGroqClient(String groqKey, String prompt) {
        List<String> modelsToTry = new ArrayList<>();
        if (visionIqGroqModel != null && !visionIqGroqModel.isBlank()) {
            modelsToTry.add(visionIqGroqModel.trim());
        }
        for (String fallback : List.of("openai/gpt-oss-20b", "qwen/qwen3.8-27b", "openai/gpt-oss-120b")) {
            if (!modelsToTry.contains(fallback)) {
                modelsToTry.add(fallback);
            }
        }

        for (String modelName : modelsToTry) {
            Map<String, Object> userMessage = Map.of("role", "user", "content", prompt);
            Map<String, Object> requestBody = Map.of(
                    "model", modelName,
                    "messages", List.of(userMessage),
                    "temperature", 0.2
            );

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(groqKey);

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);

            try {
                @SuppressWarnings("unchecked")
                Map<?, ?> response = restTemplate.postForObject(GROQ_COMPLETIONS_URL, entity, Map.class);
                if (response == null || !response.containsKey("choices")) continue;

                List<?> choices = asRawList(response.get("choices"));
                if (choices == null || choices.isEmpty()) continue;

                Map<?, ?> firstChoice = asRawMap(choices.get(0));
                if (firstChoice == null) continue;

                Map<?, ?> message = asRawMap(firstChoice.get("message"));
                if (message == null || message.get("content") == null) continue;

                String text = message.get("content").toString().trim();
                if (text.isBlank()) {
                    System.out.println("[WARN] Groq model `" + modelName + "` returned blank content, trying next model...");
                    continue;
                }
                return text;
            } catch (HttpClientErrorException.NotFound e) {
                System.out.println("[WARN] Groq model `" + modelName + "` unavailable (404), trying next model...");
            } catch (HttpClientErrorException.TooManyRequests | HttpServerErrorException e) {
                System.out.println("[WARN] Groq model `" + modelName + "` temporarily unavailable (" + e.getStatusCode() + "), trying next model...");
            } catch (Exception e) {
                System.out.println("[WARN] visionIQ Groq client error (" + modelName + "): " + e.getMessage());
            }
        }
        return null;
    }

    private String invokeDedicatedGeminiClient(String key, String prompt) {
        List<String> modelsToTry = new ArrayList<>();
        if (visionIqAiModel != null && !visionIqAiModel.isBlank()) {
            modelsToTry.add(visionIqAiModel.trim());
        }
        for (String fallback : List.of("gemini-3.5-flash-lite", "gemini-flash-lite-latest", "gemini-3-flash-preview", "gemini-2.5-flash")) {
            if (!modelsToTry.contains(fallback)) {
                modelsToTry.add(fallback);
            }
        }

        Map<String, Object> textPart = Map.of("text", prompt);
        Map<String, Object> content = Map.of("parts", List.of(textPart));
        Map<String, Object> requestBody = Map.of(
                "contents", List.of(content),
                "generationConfig", Map.of("temperature", 0.2)
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);

        for (String modelName : modelsToTry) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + modelName
                    + ":generateContent?key=" + key;
            try {
                @SuppressWarnings("unchecked")
                Map<?, ?> response = restTemplate.postForObject(url, entity, Map.class);
                if (response == null || !response.containsKey("candidates")) continue;

                List<?> candidates = asRawList(response.get("candidates"));
                if (candidates == null || candidates.isEmpty()) continue;

                Map<?, ?> first = asRawMap(candidates.get(0));
                if (first == null) continue;

                Map<?, ?> contentResp = asRawMap(first.get("content"));
                if (contentResp == null) continue;

                List<?> parts = asRawList(contentResp.get("parts"));
                if (parts == null || parts.isEmpty()) continue;

                Map<?, ?> part = asRawMap(parts.get(0));
                if (part == null || part.get("text") == null) continue;

                return part.get("text").toString().trim();

            } catch (HttpClientErrorException.NotFound e) {
                System.out.println("[WARN] Gemini model `" + modelName + "` unavailable (404), trying next model...");
            } catch (HttpClientErrorException.TooManyRequests | HttpServerErrorException e) {
                System.out.println("[WARN] Gemini model `" + modelName + "` temporarily unavailable (" + e.getStatusCode() + "), trying next model...");
            } catch (Exception e) {
                System.out.println("[WARN] visionIQ AI client error (" + modelName + "): " + e.getMessage());
                if (e.getMessage() != null && e.getMessage().contains("API_KEY_INVALID")) {
                    return null;
                }
            }
        }
        return null;
    }

    public String analyzeRouteWithWeather(String origin, String destination, String cargoType, String weatherSummary) {
        String prompt = buildRouteRiskPrompt(origin, destination, cargoType, weatherSummary);
        String aiResponse = callGemini(prompt);
        if (aiResponse == null || aiResponse.isBlank()) {
            return generateFallbackInsight(origin, destination, cargoType);
        }
        return aiResponse;
    }

    private String buildRouteRiskPrompt(String origin, String destination, String cargoType, String weatherSummary) {
        String safeCargoType = (cargoType == null || cargoType.isBlank()) ? GENERAL_GOODS : cargoType.trim();
        return "You are an intelligent logistics decision engine.\nAnalyze the shipment and generate a professional risk insight.\n\nShipment Details:\n- Origin: " + origin + "\n- Destination: " + destination + "\n- Cargo: " + safeCargoType + "\n- Conditions: " + weatherSummary + "\n\nRules:\n1. Output only 1 short sentence\n2. No emojis, no symbols, no formatting\n3. Sound like a logistics platform, not a chatbot\n4. Focus on risk, speed, and reliability\n5. Avoid generic phrases\n\nNow generate the insight:";
    }

    public Map<String, Integer> getCargoModeSuitability(String cargoType) {
        String safeCargoType = (cargoType == null || cargoType.isBlank()) ? GENERAL_GOODS : cargoType.trim();

        String prompt = """
        You are a logistics engine. Rate how suitable "%s" is for different transport modes.
        IMPORTANT RULES:
        - Return ONLY valid JSON, no markdown, no explanation.
        - The keys must be EXACTLY "Air", "Road", and "Rail".
        - The values must be integers from 1 to 100 representing suitability.
        Example: {"Air": 20, "Road": 80, "Rail": 90}
        """.formatted(safeCargoType);

        String response = callGemini(prompt);
        Map<String, Integer> defaultScores = Map.of("Air", 65, "Road", 65, "Rail", 65);

        if (response == null || response.isBlank()) {
            return defaultScores;
        }

        try {
            String cleanJson = JsonUtil.extractJson(response);
            @SuppressWarnings("unchecked")
            Map<String, Integer> map = mapper.readValue(cleanJson, mapper.getTypeFactory().constructMapType(Map.class, String.class, Integer.class));
            return map.isEmpty() ? defaultScores : map;
        } catch (Exception e) {
            return defaultScores;
        }
    }

    public String resolveCargoCategory(String cargoType) {
        String safeCargoType = (cargoType == null || cargoType.isBlank()) ? GENERAL_GOODS : cargoType.trim();

        String prompt = """
        You are a logistics classification engine.
        Classify the following cargo type into EXACTLY ONE of these categories:
        - B2B_FREIGHT (heavy industrial, wholesale, raw materials, bulk commercial goods)
        - E_COMMERCE (electronics, retail parcels, documents, clothing, gadgets, small items)
        - HOUSEHOLD (furniture, home appliances, personal belongings, home relocation)
        - COLD_CHAIN (food, pharma, perishable, frozen, dairy, chemicals, medical supplies)
        - GENERAL (if none of the above fit)

        RULES:
        - Return ONLY the category name, nothing else.
        - No explanation, no punctuation, no quotes.

        Cargo: "%s"
        """.formatted(safeCargoType);

        String response = callGemini(prompt);

        if (response == null || response.isBlank()) {
            return "GENERAL";
        }

        String cleaned = response.trim().toUpperCase().replace(" ", "_");

        if (Set.of("B2B_FREIGHT", "E_COMMERCE", "HOUSEHOLD", "COLD_CHAIN", "GENERAL").contains(cleaned)) {
            return cleaned;
        }

        return "GENERAL";
    }

    private String generateFallbackInsight(String origin, String destination, String cargoType) {
        String cargo = (cargoType == null || cargoType.isBlank()) ? "general goods" : cargoType.toLowerCase();
        StringBuilder insight = new StringBuilder();
        insight.append("Optimized route from ").append(origin).append(" to ").append(destination).append(" configured for ");

        if (cargo.contains("electronic") || cargo.contains("fragile")) {
            insight.append("fragile shipments with reduced handling risk, ");
        } else if (cargo.contains("food") || cargo.contains("perishable") || cargo.contains("pharma")) {
            insight.append("temperature-sensitive cargo requiring fast transit, ");
        } else {
            insight.append("general freight movement, ");
        }

        insight.append("balancing delivery speed and reliability ");
        if (origin != null && origin.equalsIgnoreCase(destination)) {
            insight.append("within the local distribution network.");
        } else {
            insight.append("across the verified intercity corridor.");
        }
        return insight.toString();
    }

    private Map<?, ?> asRawMap(Object value) { return value instanceof Map<?, ?> map ? map : null; }
    private List<?> asRawList(Object value) { return value instanceof List<?> list ? list : null; }
}
