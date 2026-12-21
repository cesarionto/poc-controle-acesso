package br.com.csr.poc.cesinhaia;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Chamada REST ao Gemini (generateContent) com declaração de ferramentas. */
@ApplicationScoped
public class GeminiClient {

    public static class GeminiException extends RuntimeException {
        /** Status HTTP devolvido pelo Gemini; 0 quando a chamada não chegou a ter resposta. */
        public int status;

        public GeminiException(String m) {
            super(m);
        }
    }

    /** Recebe cada tentativa de chamada HTTP, com ou sem sucesso, para o passo a passo do chat. */
    public interface Observador {
        void tentativa(String url, String modelo, int status, long ms, String erro, JsonNode content);
    }

    @ConfigProperty(name = "gemini.api-key")
    java.util.Optional<String> apiKey;
    @ConfigProperty(name = "gemini.model")
    String modelo;
    @ConfigProperty(name = "gemini.base-url")
    String baseUrl;
    @ConfigProperty(name = "gemini.fallback-models")
    java.util.Optional<String> reservas;
    @ConfigProperty(name = "gemini.timeout-seconds", defaultValue = "25")
    int timeout;
    @Inject
    ObjectMapper json;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public boolean configurado() {
        return apiKey.isPresent() && !apiKey.get().isBlank();
    }

    /** Devolve o "content" do primeiro candidato, exatamente como veio (para ser reenviado no histórico). */
    public JsonNode gerar(String instrucao, ArrayNode contents, List<Ferramenta> ferramentas, Observador obs) {
        if (!configurado()) {
            throw new GeminiException("A variável de ambiente GEMINI_API_KEY não está configurada no servidor.");
        }
        ObjectNode corpo = json.createObjectNode();
        corpo.putObject("systemInstruction").putArray("parts").addObject().put("text", instrucao);
        corpo.set("contents", contents);
        if (!ferramentas.isEmpty()) {
            ArrayNode decls = corpo.putArray("tools").addObject().putArray("functionDeclarations");
            for (Ferramenta f : ferramentas) {
                ObjectNode d = decls.addObject();
                d.put("name", f.nome);
                d.put("description", f.descricao);
                if (f.parametros.path("properties").size() > 0) {
                    d.set("parameters", f.parametros);
                }
            }
        }
        String corpoJson;
        try {
            corpoJson = json.writeValueAsString(corpo);
        } catch (Exception e) {
            throw new GeminiException("Não foi possível montar o pedido ao Gemini.");
        }
        List<String> modelos = new java.util.ArrayList<>();
        modelos.add(modelo.trim());
        for (String m : reservas.orElse("").split(",")) {
            if (!m.isBlank() && !modelos.contains(m.trim())) {
                modelos.add(m.trim());
            }
        }
        // Alta demanda costuma ser passageira: o principal é tentado duas vezes antes das reservas.
        modelos.add(1, modelos.get(0));
        for (int i = 0; i < modelos.size(); i++) {
            String url = baseUrl + "/v1beta/models/" + modelos.get(i) + ":generateContent";
            long t0 = System.currentTimeMillis();
            try {
                JsonNode content = chamar(modelos.get(i), corpoJson);
                obs.tentativa(url, modelos.get(i), 200, System.currentTimeMillis() - t0, null, content);
                return content;
            } catch (Indisponivel e) {
                obs.tentativa(url, modelos.get(i), e.status, System.currentTimeMillis() - t0, e.getMessage(), null);
                if (i == 0) {
                    pausar(1200);
                }
            } catch (GeminiException e) {
                obs.tentativa(url, modelos.get(i), e.status, System.currentTimeMillis() - t0, e.getMessage(), null);
                throw e;
            }
        }
        throw new GeminiException("O Gemini está indisponível no momento (alta demanda ou sem resposta nos modelos "
                + String.join(", ", modelos.subList(1, modelos.size())) + "). Tente de novo em instantes.");
    }

    private static void pausar(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Falha que justifica tentar outro modelo: indisponível, sem cota, descontinuado ou lento demais. */
    private static class Indisponivel extends GeminiException {
        Indisponivel(String m) {
            super(m);
        }
    }

    private JsonNode chamar(String nomeModelo, String corpoJson) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/v1beta/models/" + nomeModelo + ":generateContent"))
                    .timeout(Duration.ofSeconds(timeout))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey.get().trim())
                    .POST(HttpRequest.BodyPublishers.ofString(corpoJson, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode raiz = json.readTree(resp.body());
            int status = resp.statusCode();
            if (status != 200) {
                String detalhe = raiz.path("error").path("message").asText("sem detalhe");
                String msg = "O Gemini (" + nomeModelo + ") respondeu com erro " + status + ": " + detalhe;
                GeminiException falha = status == 404 || status == 429 || status >= 500
                        ? new Indisponivel(msg) : new GeminiException(msg);
                falha.status = status;
                throw falha;
            }
            JsonNode content = raiz.path("candidates").path(0).path("content");
            if (content.isMissingNode() || !content.has("parts")) {
                String motivo = raiz.path("candidates").path(0).path("finishReason").asText("sem conteúdo");
                throw new GeminiException("O Gemini não devolveu resposta (" + motivo + ").");
            }
            return content;
        } catch (GeminiException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new Indisponivel("O Gemini (" + nomeModelo + ") não respondeu em " + timeout + " segundos.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GeminiException("A chamada ao Gemini foi interrompida.");
        } catch (Exception e) {
            throw new GeminiException("Não foi possível falar com o Gemini: " + e.getClass().getSimpleName());
        }
    }
}
