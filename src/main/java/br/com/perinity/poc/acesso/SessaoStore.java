package br.com.perinity.poc.acesso;

import jakarta.enterprise.context.ApplicationScoped;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Sessões em memória. No produto, a identidade vem do Keycloak; aqui é só o suficiente para a PoC. */
@ApplicationScoped
public class SessaoStore {
    public static final String COOKIE = "POC_SESSAO";

    private final Map<String, Long> sessoes = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public String abrir(Long usuarioId) {
        byte[] b = new byte[32];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        sessoes.put(token, usuarioId);
        return token;
    }

    public Long usuarioDe(String token) {
        return token == null ? null : sessoes.get(token);
    }

    public void fechar(String token) {
        if (token != null) {
            sessoes.remove(token);
        }
    }
}
