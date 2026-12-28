package br.com.csr.poc.acesso;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Escrita no Keycloak a partir da administração da aplicação: criar a identidade, definir a senha
 * e colocar ou tirar a pessoa dos grupos do provedor. A aplicação entra com a conta de serviço do
 * próprio cliente OIDC, que no realm só recebe os papéis de gerenciar usuários e consultar grupos.
 * O Keycloak continua sendo a única fonte da participação nos grupos governados por ele: a tela
 * grava lá, e o token traz de volta.
 */
@ApplicationScoped
public class ProvedorService {

    @ConfigProperty(name = "poc.keycloak.url")
    String base;
    @ConfigProperty(name = "poc.keycloak.realm")
    String realm;
    @ConfigProperty(name = "quarkus.oidc.client-id")
    String clientId;
    @ConfigProperty(name = "quarkus.oidc.credentials.secret")
    String segredo;

    @Inject
    ObjectMapper json;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    /** Identificador (sub) do usuário com este login no Keycloak, ou null. */
    public String buscarPorLogin(String login) {
        JsonNode lista = chamar("GET", "/users?exact=true&username=" + codificar(login), null).corpo;
        for (JsonNode u : lista) {
            if (login.equalsIgnoreCase(u.path("username").asText())) {
                return u.path("id").asText();
            }
        }
        return null;
    }

    /** Cria a identidade com senha provisória (trocada no primeiro acesso) e devolve o sub. */
    public String criarUsuario(String login, String nome, String email, String senhaProvisoria) {
        ObjectNode u = json.createObjectNode();
        u.put("username", login);
        u.put("enabled", true);
        u.put("email", email);
        u.put("emailVerified", true);
        String n = nome.trim();
        int corte = n.indexOf(' ');
        u.put("firstName", corte < 0 ? n : n.substring(0, corte));
        u.put("lastName", corte < 0 ? n : n.substring(corte + 1).trim());
        Resposta r = chamar("POST", "/users", u);
        if (r.status == 409) {
            throw new RegraException("O Keycloak já tem um usuário com este login ou e-mail.");
        }
        exigir(r, "criar o usuário");
        String sub = buscarPorLogin(login);
        if (sub == null) {
            throw new RegraException("O Keycloak criou o usuário, mas não foi possível localizá-lo.");
        }
        definirSenha(sub, senhaProvisoria);
        return sub;
    }

    public void definirSenha(String sub, String senhaProvisoria) {
        ObjectNode c = json.createObjectNode();
        c.put("type", "password");
        c.put("value", senhaProvisoria);
        c.put("temporary", true);
        Resposta r = chamar("PUT", "/users/" + sub + "/reset-password", c);
        if (r.status == 400) {
            throw new RegraException("O Keycloak recusou a senha (política de senha do realm).");
        }
        exigir(r, "definir a senha");
    }

    /**
     * Deixa a pessoa, no Keycloak, exatamente nos grupos "desejados" dentre os "governados".
     * Grupos do provedor que a aplicação não governa não são tocados.
     */
    public void ajustarGrupos(String sub, Set<String> governados, Set<String> desejados) {
        if (governados.isEmpty()) {
            return;
        }
        Map<String, String> idPorNome = new HashMap<>();
        for (JsonNode g : chamar("GET", "/groups?briefRepresentation=true&max=1000", null).corpo) {
            idPorNome.put(g.path("name").asText(), g.path("id").asText());
        }
        Set<String> atuais = new HashSet<>();
        for (JsonNode g : chamar("GET", "/users/" + sub + "/groups?briefRepresentation=true&max=1000", null).corpo) {
            atuais.add(g.path("name").asText());
        }
        for (String nome : governados) {
            boolean deve = desejados.contains(nome);
            boolean esta = atuais.contains(nome);
            if (deve == esta) {
                continue;
            }
            String gid = idPorNome.get(nome);
            if (gid == null) {
                if (deve) {
                    throw new RegraException("O grupo \"" + nome + "\" não existe no Keycloak.");
                }
                continue;
            }
            exigir(chamar(deve ? "PUT" : "DELETE", "/users/" + sub + "/groups/" + gid, null),
                    (deve ? "incluir no" : "retirar do") + " grupo " + nome);
        }
    }

    // ---------- HTTP ----------

    private record Resposta(int status, JsonNode corpo) {
    }

    private void exigir(Resposta r, String oQue) {
        if (r.status == 401 || r.status == 403) {
            throw new RegraException("A aplicação não tem permissão no Keycloak para " + oQue
                    + ". Confira, no cliente, os papéis da conta de serviço (manage-users, query-groups) e o escopo opcional kc-admin-api.");
        }
        if (r.status >= 300) {
            throw new RegraException("O Keycloak recusou " + oQue + " (HTTP " + r.status + ").");
        }
    }

    private Resposta chamar(String metodo, String caminho, JsonNode corpo) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + "/admin/realms/" + realm + caminho))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + token())
                    .header("Content-Type", "application/json");
            b.method(metodo, corpo == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corpo)));
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            String t = r.body() == null ? "" : r.body().trim();
            JsonNode n = t.startsWith("{") || t.startsWith("[") ? json.readTree(t) : json.createArrayNode();
            if (metodo.equals("GET")) {
                exigir(new Resposta(r.statusCode(), n), "consultar usuários e grupos");
            }
            return new Resposta(r.statusCode(), n);
        } catch (RegraException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RegraException("A chamada ao Keycloak foi interrompida.");
        } catch (Exception e) {
            throw new RegraException("Não foi possível falar com o Keycloak: " + e.getClass().getSimpleName() + ".");
        }
    }

    /**
     * Token da conta de serviço (client credentials), pedido a cada operação: é uma tela de administração.
     * Nas versões recentes do Keycloak a API de administração exige a audiência dela no token, que vem do
     * escopo opcional "kc-admin-api". Onde esse escopo não existe, o pedido é refeito sem ele.
     */
    private String token() throws Exception {
        HttpResponse<String> r = pedirToken("&scope=kc-admin-api");
        if (r.statusCode() == 400 && r.body() != null && r.body().contains("invalid_scope")) {
            r = pedirToken("");
        }
        if (r.statusCode() != 200) {
            throw new RegraException("A aplicação não conseguiu entrar no Keycloak com a conta de serviço (HTTP "
                    + r.statusCode() + "). Confira se \"Service accounts roles\" está ligado no cliente.");
        }
        return json.readTree(r.body()).path("access_token").asText();
    }

    private HttpResponse<String> pedirToken(String extra) throws Exception {
        String form = "grant_type=client_credentials&client_id=" + codificar(clientId) + "&client_secret="
                + codificar(segredo) + extra;
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/realms/" + realm + "/protocol/openid-connect/token"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static String codificar(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
