package br.com.perinity.poc.web;

import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/")
@Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
public class HomeResource {

    @Inject
    @Location("home")
    Template home;
    @Inject
    Paginas paginas;

    @GET
    public String painel() {
        return paginas.de(home).render();
    }
}
