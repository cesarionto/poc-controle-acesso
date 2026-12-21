package br.com.perinity.poc.web;

import br.com.perinity.poc.acesso.ContextoAcesso;
import br.com.perinity.poc.acesso.SessaoStore;
import br.com.perinity.poc.acesso.Usuario;
import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import jakarta.inject.Inject;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import java.net.URI;

@Path("/login")
@Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
public class LoginResource {

    @Inject
    @Location("login")
    Template login;
    @Inject
    SessaoStore sessoes;
    @Inject
    ContextoAcesso contexto;
    @Inject
    br.com.perinity.poc.audara.AudaraService audara;

    @GET
    public Response tela() {
        if (contexto.usuario() != null) {
            return Paginas.ir("/");
        }
        return Response.ok(login.data("erro", contexto.erro() == null ? "" : contexto.erro()).render()).build();
    }

    @POST
    public Response entrar(@FormParam("login") String usuario, @FormParam("senha") String senha) {
        Usuario u = usuario == null ? null : Usuario.find("login", usuario.trim()).firstResult();
        if (u == null || !u.ativo || senha == null || !BcryptUtil.matches(senha, u.senhaHash)) {
            return Paginas.irErro("/login", "Usuário ou senha inválidos.");
        }
        return Response.seeOther(URI.create("/")).cookie(cookie(sessoes.abrir(u.id), -1)).build();
    }

    @POST
    @Path("/sair")
    public Response sair() {
        if (contexto.token() != null) {
            audara.limpar(contexto.token());
        }
        sessoes.fechar(contexto.token());
        return Response.seeOther(URI.create("/login")).cookie(cookie("", 0)).build();
    }

    private NewCookie cookie(String valor, int maxAge) {
        return new NewCookie.Builder(SessaoStore.COOKIE).value(valor).path("/").httpOnly(true)
                .sameSite(NewCookie.SameSite.STRICT).maxAge(maxAge).build();
    }
}
