package br.com.csr.poc.web;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * Página pública mostrada depois da saída. O caminho /sair não existe como endpoint: a extensão
 * OIDC o intercepta, encerra a sessão no Keycloak e devolve a pessoa para cá.
 */
@Path("/saiu")
public class SaidaResource {

    @GET
    @Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
    public String saiu() {
        return "<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>Você saiu · PoC Controle de Acesso</title><link rel=\"stylesheet\" href=\"/app.css?v=5\"></head>"
                + "<body style=\"font-family:system-ui,sans-serif;background:#f8fafc;display:flex;min-height:100vh;"
                + "align-items:center;justify-content:center\"><div class=\"cartao\" style=\"max-width:22rem;text-align:center\">"
                + "<h1 class=\"titulo\">Você saiu</h1><p style=\"color:#64748b;margin-bottom:1rem\">A sessão foi encerrada "
                + "aqui e no Keycloak.</p><a class=\"btn btn-primario\" href=\"/\">Entrar de novo</a>"
                + "<script>Object.keys(sessionStorage).forEach(function(k){if(k.indexOf('poc.chat')===0)"
                + "sessionStorage.removeItem(k);});</script></div></body></html>";
    }
}
