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

/**
 * Chamada REST ao Ollama (POST /api/chat) com ferramentas. O histórico do chat é guardado em um
 * formato próprio da aplicação (papel + partes de texto, chamada de ferramenta e resultado); esta
 * classe traduz esse formato para as mensagens do Ollama na ida e de volta na resposta.
 */
@ApplicationScoped
public class OllamaClient {

    public static class ModeloException extends RuntimeException {
        /** Status HTTP devolvido pelo Ollama; 0 quando a chamada não chegou a ter resposta. */
        public int status;

        public ModeloException(String m) {
            super(m);
        }
    }

    /** Recebe cada tentativa de chamada HTTP, com ou sem sucesso, para o passo a passo do chat. */
    public interface Observador {
        void tentativa(String url, String modelo, int status, long ms, String erro, JsonNode content);
    }

    @ConfigProperty(name = "ollama.api-key")
    java.util.Optional<String> apiKey;
    @ConfigProperty(name = "ollama.model")
    String modelo;
    @ConfigProperty(name = "ollama.base-url")
    String baseUrl;
    @ConfigProperty(name = "ollama.fallback-models")
    java.util.Optional<String> reservas;
    @ConfigProperty(name = "ollama.timeout-seconds", defaultValue = "60")
    int timeout;
    @Inject
    ObjectMapper json;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private boolean temChave() {
        return apiKey.isPresent() && !apiKey.get().isBlank();
    }

    /** O Ollama hospedado (ollama.com) exige chave; um Ollama na própria máquina, não. */
    public boolean configurado() {
        return temChave() || !baseUrl.contains("ollama.com");
    }

    /** Devolve a resposta do modelo no formato do histórico: { role: "model", parts: [...] }. */
    public JsonNode gerar(String instrucao, ArrayNode contents, List<Ferramenta> ferramentas, Observador obs) {
        if (!configurado()) {
            throw new ModeloException("A variável de ambiente KEY_OLLAMA não está configurada no servidor.");
        }
        ObjectNode corpo = json.createObjectNode();
        corpo.put("stream", false);
        ArrayNode mensagens = corpo.putArray("messages");
        mensagens.addObject().put("role", "system").put("content", instrucao);
        for (JsonNode c : contents) {
            traduzir(c, mensagens);
        }
        if (!ferramentas.isEmpty()) {
            ArrayNode tools = corpo.putArray("tools");
            for (Ferramenta f : ferramentas) {
                ObjectNode fn = tools.addObject().put("type", "function").putObject("function");
                fn.put("name", f.nome);
                fn.put("description", f.descricao);
                JsonNode p = minusculas(f.parametros.deepCopy());
                if (!p.has("properties")) {
                    ObjectNode vazio = json.createObjectNode();
                    vazio.put("type", "object");
                    vazio.putObject("properties");
                    p = vazio;
                }
                fn.set("parameters", p);
            }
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
        String url = baseUrl + "/api/chat";
        for (int i = 0; i < modelos.size(); i++) {
            long t0 = System.currentTimeMillis();
            try {
                corpo.put("model", modelos.get(i));
                JsonNode content = chamar(url, modelos.get(i), json.writeValueAsString(corpo));
                obs.tentativa(url, modelos.get(i), 200, System.currentTimeMillis() - t0, null, content);
                return content;
            } catch (Indisponivel e) {
                obs.tentativa(url, modelos.get(i), e.status, System.currentTimeMillis() - t0, e.getMessage(), null);
                if (i == 0) {
                    pausar(1200);
                }
            } catch (ModeloException e) {
                obs.tentativa(url, modelos.get(i), e.status, System.currentTimeMillis() - t0, e.getMessage(), null);
                throw e;
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new ModeloException("Não foi possível montar o pedido ao Ollama.");
            }
        }
        throw new ModeloException("O Ollama está indisponível no momento (alta demanda ou sem resposta nos modelos "
                + String.join(", ", modelos.subList(1, modelos.size())) + "). Tente de novo em instantes.");
    }

    /** Uma entrada do histórico vira uma ou mais mensagens do Ollama. */
    private void traduzir(JsonNode c, ArrayNode mensagens) {
        boolean doModelo = "model".equals(c.path("role").asText());
        StringBuilder texto = new StringBuilder();
        ArrayNode chamadas = json.createArrayNode();
        for (JsonNode parte : c.path("parts")) {
            if (parte.has("functionResponse")) {
                JsonNode fr = parte.get("functionResponse");
                mensagens.addObject().put("role", "tool").put("tool_name", fr.path("name").asText())
                        .put("content", fr.path("response").toString());
            } else if (parte.has("functionCall")) {
                ObjectNode fn = chamadas.addObject().putObject("function");
                fn.put("name", parte.path("functionCall").path("name").asText());
                fn.set("arguments", parte.path("functionCall").path("args"));
            } else if (parte.has("text")) {
                texto.append(parte.get("text").asText());
            }
        }
        if (doModelo) {
            ObjectNode m = mensagens.addObject().put("role", "assistant").put("content", texto.toString());
            if (!chamadas.isEmpty()) {
                m.set("tool_calls", chamadas);
            }
        } else if (texto.length() > 0) {
            mensagens.addObject().put("role", "user").put("content", texto.toString());
        }
    }

    /** O catálogo declara os tipos em maiúsculas (OBJECT, STRING); o Ollama espera JSON Schema. */
    private JsonNode minusculas(JsonNode n) {
        if (n.isObject()) {
            ObjectNode o = (ObjectNode) n;
            if (o.path("type").isTextual()) {
                o.put("type", o.get("type").asText().toLowerCase());
            }
            o.forEach(this::minusculas);
        } else if (n.isArray()) {
            n.forEach(this::minusculas);
        }
        return n;
    }

    private static void pausar(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Falha que justifica tentar outro modelo: indisponível, sem cota, inexistente ou lento demais. */
    private static class Indisponivel extends ModeloException {
        Indisponivel(String m) {
            super(m);
        }
    }

    private JsonNode chamar(String url, String nomeModelo, String corpoJson) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create(url))
                    .timeout(Duration.ofSeconds(timeout))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(corpoJson, StandardCharsets.UTF_8));
            if (temChave()) {
                b.header("Authorization", "Bearer " + apiKey.get().trim());
            }
            HttpResponse<String> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = resp.statusCode();
            String texto = resp.body() == null ? "" : resp.body().trim();
            JsonNode raiz = texto.startsWith("{") ? json.readTree(texto) : json.createObjectNode();
            if (status != 200) {
                JsonNode erro = raiz.path("error");
                String detalhe = erro.isTextual() ? erro.asText() : erro.path("message").asText("sem detalhe");
                String msg = status == 401
                        ? "O Ollama recusou a chave (erro 401). Confira a variável KEY_OLLAMA."
                        : status == 403
                                ? "O Ollama negou o acesso desta conta (erro 403): " + detalhe
                                : "O Ollama (" + nomeModelo + ") respondeu com erro " + status + ": " + detalhe;
                ModeloException falha = status == 404 || status == 429 || status >= 500
                        ? new Indisponivel(msg) : new ModeloException(msg);
                falha.status = status;
                throw falha;
            }
            JsonNode m = raiz.path("message");
            ObjectNode content = json.createObjectNode();
            content.put("role", "model");
            ArrayNode partes = content.putArray("parts");
            String fala = m.path("content").asText("");
            if (!fala.isBlank()) {
                partes.addObject().put("text", fala);
            }
            for (JsonNode tc : m.path("tool_calls")) {
                ObjectNode fc = partes.addObject().putObject("functionCall");
                fc.put("name", tc.path("function").path("name").asText());
                JsonNode args = tc.path("function").path("arguments");
                // Alguns modelos devolvem os argumentos como texto JSON em vez de objeto.
                fc.set("args", args.isTextual() ? json.readTree(args.asText()) : args.isObject() ? args : json.createObjectNode());
            }
            if (partes.isEmpty()) {
                throw new ModeloException("O Ollama não devolveu resposta (" + raiz.path("done_reason").asText("sem conteúdo") + ").");
            }
            return content;
        } catch (ModeloException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new Indisponivel("O Ollama (" + nomeModelo + ") não respondeu em " + timeout + " segundos.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModeloException("A chamada ao Ollama foi interrompida.");
        } catch (Exception e) {
            throw new ModeloException("Não foi possível falar com o Ollama: " + e.getClass().getSimpleName());
        }
    }
}
