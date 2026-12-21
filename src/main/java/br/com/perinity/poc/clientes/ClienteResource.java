package br.com.perinity.poc.clientes;

import br.com.perinity.poc.acesso.Requer;
import br.com.perinity.poc.vendas.Venda;
import br.com.perinity.poc.web.Paginas;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/clientes")
@Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
public class ClienteResource {

    @Inject
    @Location("clientes/lista")
    Template lista;
    @Inject
    @Location("clientes/form")
    Template form;
    @Inject
    Paginas paginas;

    @GET
    @Requer("clientes.cliente.ver")
    public String listar() {
        return paginas.de(lista).data("clientes", Cliente.list("order by nome")).render();
    }

    @GET
    @Path("/novo")
    @Requer("clientes.cliente.criar")
    public String novo() {
        return paginas.de(form).data("cliente", new Cliente()).data("acao", "/clientes").render();
    }

    @POST
    @Transactional
    @Requer("clientes.cliente.criar")
    public Response criar(@FormParam("nome") String nome, @FormParam("email") String email,
            @FormParam("telefone") String telefone, @FormParam("cpfCnpj") String cpfCnpj) {
        if (nome == null || nome.isBlank()) {
            return Paginas.irErro("/clientes/novo", "Informe o nome.");
        }
        Cliente c = new Cliente();
        preencher(c, nome, email, telefone, cpfCnpj);
        c.persist();
        return Paginas.irOk("/clientes", "Cliente criado.");
    }

    @GET
    @Path("/{id}/editar")
    @Requer("clientes.cliente.editar")
    public Response editar(@PathParam("id") Long id) {
        Cliente c = Cliente.findById(id);
        if (c == null) {
            return Paginas.irErro("/clientes", "Cliente não encontrado.");
        }
        return Response.ok(paginas.de(form).data("cliente", c).data("acao", "/clientes/" + id).render()).build();
    }

    @POST
    @Path("/{id}")
    @Transactional
    @Requer("clientes.cliente.editar")
    public Response salvar(@PathParam("id") Long id, @FormParam("nome") String nome, @FormParam("email") String email,
            @FormParam("telefone") String telefone, @FormParam("cpfCnpj") String cpfCnpj) {
        Cliente c = Cliente.findById(id);
        if (c == null) {
            return Paginas.irErro("/clientes", "Cliente não encontrado.");
        }
        if (nome == null || nome.isBlank()) {
            return Paginas.irErro("/clientes/" + id + "/editar", "Informe o nome.");
        }
        preencher(c, nome, email, telefone, cpfCnpj);
        return Paginas.irOk("/clientes", "Cliente alterado.");
    }

    @POST
    @Path("/{id}/excluir")
    @Transactional
    @Requer("clientes.cliente.excluir")
    public Response excluir(@PathParam("id") Long id) {
        Cliente c = Cliente.findById(id);
        if (c == null) {
            return Paginas.irErro("/clientes", "Cliente não encontrado.");
        }
        if (Venda.count("cliente", c) > 0) {
            return Paginas.irErro("/clientes", "Este cliente tem vendas registradas e não pode ser excluído.");
        }
        c.delete();
        return Paginas.irOk("/clientes", "Cliente excluído.");
    }

    private void preencher(Cliente c, String nome, String email, String telefone, String cpfCnpj) {
        c.nome = nome.trim();
        c.email = email;
        c.telefone = telefone;
        c.cpfCnpj = cpfCnpj;
    }
}
