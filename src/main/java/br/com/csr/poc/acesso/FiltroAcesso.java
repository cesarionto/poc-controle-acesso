package br.com.csr.poc.acesso;

import br.com.csr.poc.acesso.Decisao.Origem;
import br.com.csr.poc.acesso.IdentidadeService.Identidade;
import br.com.csr.poc.acesso.IdentidadeService.Resultado;
import br.com.csr.poc.web.Paginas;
import io.quarkus.oidc.IdToken;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * Roda antes de todo endpoint. A autenticação já foi feita pelo Keycloak (OIDC); aqui o token
 * vira o usuário da instalação e, se o endpoint declara {@link Requer}, o serviço de autorização
 * é consultado. Esconder botão na tela é só conveniência: quem barra é este filtro.
 */
public class FiltroAcesso {

    /** Sessão do provedor → usuário local e o token já sincronizado (para não gravar a cada requisição). */
    private static final Map<String, long[]> SINCRONIZADOS = new ConcurrentHashMap<>();

    @Inject
    SecurityIdentity identidade;
    @Inject
    @IdToken
    JsonWebToken idToken;
    @Inject
    IdentidadeService identidades;
    @Inject
    TrilhaService trilha;
    @Inject
    ContextoAcesso contexto;
    @Inject
    AutorizacaoService autorizacao;
    @Inject
    Paginas paginas;

    @ServerRequestFilter
    public Optional<Response> filtrar(ContainerRequestContext req, ResourceInfo info) {
        String caminho = req.getUriInfo().getPath();
        contexto.mensagens(req.getUriInfo().getQueryParameters().getFirst("ok"),
                req.getUriInfo().getQueryParameters().getFirst("erro"));

        if (identidade.isAnonymous()) {
            // Só chega aqui o que a configuração deixou público (a página de saída).
            return Optional.empty();
        }

        String sessao = texto("sid");
        if (sessao == null) {
            sessao = idToken.getSubject();
        }
        long emitido = idToken.getIssuedAtTime();
        long[] visto = SINCRONIZADOS.get(sessao);
        if (visto == null || visto[1] != emitido) {
            // Token novo (login ou renovação): atualiza cadastro e grupos governados pelo provedor.
            Resultado r = identidades.sincronizar(new Identidade(idToken.getSubject(), texto("preferred_username"),
                    texto("name"), texto("email"), grupos()));
            visto = new long[] {r.usuarioId(), emitido};
            SINCRONIZADOS.put(sessao, visto);
            if (r.criado() || !r.entrou().isEmpty() || !r.saiu().isEmpty()) {
                String resumo = (r.criado() ? "primeiro acesso; " : "") + "entrou: " + r.entrou() + "; saiu: " + r.saiu();
                trilha.registrar(texto("preferred_username"), "PROVEDOR", "identidade.sincronizar",
                        "grupos vindos do Keycloak", true, resumo.length() > 250 ? resumo.substring(0, 250) : resumo);
            }
        }
        Usuario u = Usuario.findById(visto[0]);
        if (u == null || !u.ativo) {
            if (caminho.startsWith("/chat")) {
                return Optional.of(Response.status(403).type(MediaType.APPLICATION_JSON)
                        .entity("{\"erro\":\"Usuário desativado nesta instalação.\"}").build());
            }
            return Optional.of(Response.status(403).type(MediaType.TEXT_HTML + ";charset=UTF-8")
                    .entity("<!DOCTYPE html><html lang=\"pt-BR\"><meta charset=\"UTF-8\"><title>Acesso desativado</title>"
                            + "<body style=\"font-family:sans-serif;margin:3rem\"><h1>Acesso desativado</h1>"
                            + "<p>A sua identidade foi confirmada, mas o seu usuário está desativado nesta instalação.</p>"
                            + "<p><a href=\"/sair\">Sair</a></p></body></html>")
                    .build());
        }
        contexto.identificar(u, sessao);

        Requer requer = info.getResourceMethod() == null ? null : info.getResourceMethod().getAnnotation(Requer.class);
        if (requer == null && info.getResourceClass() != null) {
            requer = info.getResourceClass().getAnnotation(Requer.class);
        }
        if (requer != null) {
            Decisao d = autorizacao.decidir(contexto.usuario(), requer.value(), requer.flag(), Origem.PESSOA,
                    req.getMethod() + " " + caminho);
            if (!d.permitido()) {
                return Optional.of(paginas.negado(d));
            }
        }
        return Optional.empty();
    }

    private String texto(String claim) {
        Object v = idToken.getClaim(claim);
        return v == null ? null : String.valueOf(v);
    }

    /** Claim "groups" do token; os valores podem vir como texto simples ou como texto JSON. */
    private Collection<String> grupos() {
        Object v = idToken.getClaim("groups");
        if (!(v instanceof Collection<?> c)) {
            return List.of();
        }
        return c.stream().map(x -> x instanceof jakarta.json.JsonString s ? s.getString() : String.valueOf(x)).toList();
    }
}
