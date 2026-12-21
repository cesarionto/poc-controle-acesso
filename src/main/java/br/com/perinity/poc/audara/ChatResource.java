package br.com.perinity.poc.audara;

import br.com.perinity.poc.acesso.AutorizacaoService;
import br.com.perinity.poc.acesso.ContextoAcesso;
import br.com.perinity.poc.acesso.Funcionalidade;
import br.com.perinity.poc.acesso.RegraException;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Map;

/** API do widget de chat. A identidade vem da sessão; o corpo só traz o texto. */
@Path("/chat")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ChatResource {

    public static class Mensagem {
        public String texto;
    }

    @Inject
    ContextoAcesso contexto;
    @Inject
    AudaraService audara;
    @Inject
    AutorizacaoService autorizacao;

    @POST
    @Path("/mensagem")
    public Response mensagem(Mensagem m) {
        Response bloqueio = seDesligada();
        if (bloqueio != null) {
            return bloqueio;
        }
        if (m == null || m.texto == null || m.texto.isBlank()) {
            return Response.status(400).entity(Map.of("erro", "Escreva uma mensagem.")).build();
        }
        String texto = m.texto.length() > 2000 ? m.texto.substring(0, 2000) : m.texto;
        return Response.ok(audara.conversar(contexto.usuario(), contexto.token(), texto)).build();
    }

    @POST
    @Path("/propostas/{id}/confirmar")
    public Response confirmar(@PathParam("id") String id) {
        Response bloqueio = seDesligada();
        if (bloqueio != null) {
            return bloqueio;
        }
        try {
            return Response.ok(Map.of("texto", audara.confirmar(contexto.usuario(), contexto.token(), id))).build();
        } catch (RegraException e) {
            return Response.status(409).entity(Map.of("erro", e.getMessage())).build();
        }
    }

    @POST
    @Path("/propostas/{id}/cancelar")
    public Response cancelar(@PathParam("id") String id) {
        audara.cancelar(contexto.usuario(), contexto.token(), id);
        return Response.ok(Map.of("texto", "Proposta cancelada. Nada foi gravado.")).build();
    }

    @POST
    @Path("/limpar")
    public Response limpar() {
        audara.limpar(contexto.token());
        return Response.ok(Map.of("texto", "Conversa reiniciada.")).build();
    }

    private Response seDesligada() {
        if (!autorizacao.flagLigada(Funcionalidade.ASSISTENTE_CHAT.codigo)) {
            return Response.status(403).entity(Map.of("erro", "A assistente não está habilitada nesta instalação.")).build();
        }
        return null;
    }
}
