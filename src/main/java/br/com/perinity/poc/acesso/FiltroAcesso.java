package br.com.perinity.poc.acesso;

import br.com.perinity.poc.acesso.Decisao.Origem;
import br.com.perinity.poc.web.Paginas;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.Optional;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * Roda antes de todo endpoint. Identifica a pessoa pela sessão e, se o endpoint
 * declara {@link Requer}, consulta o serviço de autorização. Esconder botão na tela
 * é só conveniência: quem barra é este filtro.
 */
public class FiltroAcesso {

    @Inject
    SessaoStore sessoes;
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

        Cookie cookie = req.getCookies().get(SessaoStore.COOKIE);
        String token = cookie == null ? null : cookie.getValue();
        Long usuarioId = sessoes.usuarioDe(token);
        Usuario u = usuarioId == null ? null : Usuario.findById(usuarioId);
        if (u != null && u.ativo) {
            contexto.identificar(u, token);
        }

        if (caminho.startsWith("/login")) {
            return Optional.empty();
        }
        boolean api = caminho.startsWith("/chat");
        if (contexto.usuario() == null) {
            if (api) {
                return Optional.of(Response.status(401).type(MediaType.APPLICATION_JSON)
                        .entity("{\"erro\":\"Sessão expirada. Entre novamente.\"}").build());
            }
            return Optional.of(Response.seeOther(URI.create("/login")).build());
        }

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
}
