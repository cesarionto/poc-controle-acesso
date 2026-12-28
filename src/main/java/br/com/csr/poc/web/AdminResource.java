package br.com.csr.poc.web;

import br.com.csr.poc.acesso.AdminService;
import br.com.csr.poc.acesso.AutorizacaoService;
import br.com.csr.poc.acesso.ContextoAcesso;
import br.com.csr.poc.acesso.Grupo;
import br.com.csr.poc.acesso.Modulo;
import br.com.csr.poc.acesso.Perfil;
import br.com.csr.poc.acesso.Permissao;
import br.com.csr.poc.acesso.RegraException;
import br.com.csr.poc.acesso.Requer;
import br.com.csr.poc.acesso.Seed;
import br.com.csr.poc.acesso.Trilha;
import br.com.csr.poc.acesso.Usuario;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateData;
import jakarta.inject.Inject;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Administração de acessos: usuários, grupos de acesso, perfis de acesso e trilha. */
@Path("/admin")
@Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
@Requer(Seed.ADMIN_ACESSO)
public class AdminResource {

    @Inject
    @Location("admin/usuarios")
    Template usuarios;
    @Inject
    @Location("admin/usuario")
    Template usuario;
    @Inject
    @Location("admin/grupos")
    Template grupos;
    @Inject
    @Location("admin/grupo")
    Template grupo;
    @Inject
    @Location("admin/perfis")
    Template perfis;
    @Inject
    @Location("admin/perfil")
    Template perfil;
    @Inject
    @Location("admin/trilha")
    Template trilha;
    @Inject
    Paginas paginas;
    @Inject
    ContextoAcesso contexto;
    @Inject
    AdminService admin;
    @Inject
    AutorizacaoService autorizacao;

    // ---------- usuários ----------

    @GET
    @Path("/usuarios")
    public String listarUsuarios() {
        return paginas.de(usuarios).data("usuarios", Usuario.list("order by nome")).render();
    }

    @GET
    @Path("/usuarios/novo")
    public String novoUsuario() {
        return telaUsuario(new Usuario(), "/admin/usuarios");
    }

    @GET
    @Path("/usuarios/{id}")
    public Response editarUsuario(@PathParam("id") Long id) {
        Usuario u = Usuario.findById(id);
        if (u == null) {
            return Paginas.irErro("/admin/usuarios", "Usuário não encontrado.");
        }
        return Response.ok(telaUsuario(u, "/admin/usuarios/" + id)).build();
    }

    @POST
    @Path("/usuarios")
    public Response criarUsuario(@FormParam("nome") String nome, @FormParam("login") String login,
            @FormParam("email") String email, @FormParam("ativo") String ativo,
            @FormParam("grupos") List<Long> grupoIds, @FormParam("senha") String senha) {
        try {
            admin.salvarUsuario(contexto.usuario(), null, nome, login, email, ativo != null, grupoIds, senha);
            return Paginas.irOk("/admin/usuarios", "Usuário criado. No primeiro acesso ele troca a senha provisória.");
        } catch (RegraException e) {
            return Paginas.irErro("/admin/usuarios/novo", e.getMessage());
        }
    }

    @POST
    @Path("/usuarios/{id}")
    public Response salvarUsuario(@PathParam("id") Long id, @FormParam("nome") String nome,
            @FormParam("login") String login, @FormParam("email") String email,
            @FormParam("ativo") String ativo, @FormParam("grupos") List<Long> grupoIds,
            @FormParam("senha") String senha) {
        try {
            admin.salvarUsuario(contexto.usuario(), id, nome, login, email, ativo != null, grupoIds, senha);
            return Paginas.irOk("/admin/usuarios", "Usuário alterado.");
        } catch (RegraException e) {
            return Paginas.irErro("/admin/usuarios/" + id, e.getMessage());
        }
    }

    private String telaUsuario(Usuario u, String acao) {
        boolean fornecedor = admin.ehFornecedor(contexto.usuario());
        List<Opcao> opcoes = new ArrayList<>();
        for (Grupo g : Grupo.<Grupo>list("order by titulo")) {
            if (fornecedor || !AdminService.restrito(g)) {
                opcoes.add(new Opcao(String.valueOf(g.id), g.titulo, descreverGrupo(g), u.id != null && u.noGrupo(g.id),
                        br.com.csr.poc.acesso.IdentidadeService.governadoPeloProvedor(g) ? g.grupoNoProvedor : null));
            }
        }
        return paginas.de(usuario).data("u", u).data("acao", acao).data("novo", u.id == null)
                .data("grupos", opcoes)
                .data("efetivas", u.id == null ? List.of() : autorizacao.explicar(u)).render();
    }

    private String descreverGrupo(Grupo g) {
        List<String> nomes = new ArrayList<>();
        for (Perfil p : g.perfis) {
            nomes.add(p.titulo);
        }
        String perfis = nomes.isEmpty() ? "sem perfil" : "Perfis: " + String.join(", ", nomes);
        return perfis + (g.somenteProprios ? " · só registros próprios" : "") + (g.ativo ? "" : " · inativo");
    }

    // ---------- grupos de acesso ----------

    @GET
    @Path("/grupos")
    public String listarGrupos() {
        boolean fornecedor = admin.ehFornecedor(contexto.usuario());
        List<LinhaGrupo> linhas = new ArrayList<>();
        for (Grupo g : Grupo.<Grupo>list("order by titulo")) {
            if (fornecedor || !AdminService.restrito(g)) {
                linhas.add(new LinhaGrupo(g, descreverGrupo(g), Usuario.find("select u from Usuario u join u.grupos g where g.id = ?1", g.id).list().size()));
            }
        }
        return paginas.de(grupos).data("grupos", linhas).render();
    }

    @GET
    @Path("/grupos/novo")
    public String novoGrupo() {
        return telaGrupo(new Grupo(), "/admin/grupos");
    }

    @GET
    @Path("/grupos/{id}")
    public Response editarGrupo(@PathParam("id") Long id) {
        Grupo g = Grupo.findById(id);
        if (g == null || (AdminService.restrito(g) && !admin.ehFornecedor(contexto.usuario()))) {
            return Paginas.irErro("/admin/grupos", "Grupo não encontrado.");
        }
        return Response.ok(telaGrupo(g, "/admin/grupos/" + id)).build();
    }

    @POST
    @Path("/grupos")
    public Response criarGrupo(@FormParam("titulo") String titulo, @FormParam("descricao") String descricao,
            @FormParam("grupoNoProvedor") String provedor, @FormParam("ativo") String ativo,
            @FormParam("somenteProprios") String somenteProprios, @FormParam("perfis") List<Long> perfilIds) {
        return gravarGrupo(null, titulo, descricao, provedor, ativo, somenteProprios, perfilIds);
    }

    @POST
    @Path("/grupos/{id}")
    public Response salvarGrupo(@PathParam("id") Long id, @FormParam("titulo") String titulo,
            @FormParam("descricao") String descricao, @FormParam("grupoNoProvedor") String provedor,
            @FormParam("ativo") String ativo, @FormParam("somenteProprios") String somenteProprios,
            @FormParam("perfis") List<Long> perfilIds) {
        return gravarGrupo(id, titulo, descricao, provedor, ativo, somenteProprios, perfilIds);
    }

    private Response gravarGrupo(Long id, String titulo, String descricao, String provedor, String ativo,
            String somenteProprios, List<Long> perfilIds) {
        try {
            admin.salvarGrupo(contexto.usuario(), id, titulo, descricao, provedor, ativo != null, somenteProprios != null, perfilIds);
            return Paginas.irOk("/admin/grupos", "Grupo de acesso salvo.");
        } catch (RegraException e) {
            return Paginas.irErro(id == null ? "/admin/grupos/novo" : "/admin/grupos/" + id, e.getMessage());
        }
    }

    private String telaGrupo(Grupo g, String acao) {
        boolean fornecedor = admin.ehFornecedor(contexto.usuario());
        List<Opcao> opcoes = new ArrayList<>();
        for (Perfil p : Perfil.<Perfil>list("order by titulo")) {
            if (fornecedor || !AdminService.restrito(p)) {
                opcoes.add(new Opcao(String.valueOf(p.id), p.titulo, p.descricao, g.id != null && g.temPerfil(p.id)));
            }
        }
        return paginas.de(grupo).data("g", g).data("acao", acao).data("perfis", opcoes).render();
    }

    // ---------- perfis de acesso ----------

    @GET
    @Path("/perfis")
    public String listarPerfis() {
        boolean fornecedor = admin.ehFornecedor(contexto.usuario());
        List<Perfil> lst = new ArrayList<>();
        for (Perfil p : Perfil.<Perfil>list("order by titulo")) {
            if (fornecedor || !AdminService.restrito(p)) {
                lst.add(p);
            }
        }
        return paginas.de(perfis).data("perfis", lst).render();
    }

    @GET
    @Path("/perfis/novo")
    public String novoPerfil() {
        return telaPerfil(new Perfil(), "/admin/perfis");
    }

    @GET
    @Path("/perfis/{id}")
    public Response editarPerfil(@PathParam("id") Long id) {
        Perfil p = Perfil.findById(id);
        if (p == null || (AdminService.restrito(p) && !admin.ehFornecedor(contexto.usuario()))) {
            return Paginas.irErro("/admin/perfis", "Perfil não encontrado.");
        }
        return Response.ok(telaPerfil(p, "/admin/perfis/" + id)).build();
    }

    @POST
    @Path("/perfis")
    public Response criarPerfil(@FormParam("titulo") String titulo, @FormParam("descricao") String descricao,
            @FormParam("ativo") String ativo, @FormParam("permissoes") List<String> codigos) {
        return gravarPerfil(null, titulo, descricao, ativo, codigos);
    }

    @POST
    @Path("/perfis/{id}")
    public Response salvarPerfil(@PathParam("id") Long id, @FormParam("titulo") String titulo,
            @FormParam("descricao") String descricao, @FormParam("ativo") String ativo,
            @FormParam("permissoes") List<String> codigos) {
        return gravarPerfil(id, titulo, descricao, ativo, codigos);
    }

    @POST
    @Path("/perfis/{id}/duplicar")
    public Response duplicarPerfil(@PathParam("id") Long id) {
        try {
            Perfil copia = admin.duplicarPerfil(id);
            return Paginas.irOk("/admin/perfis/" + copia.id, "Perfil duplicado. Ajuste as permissões e salve.");
        } catch (RegraException e) {
            return Paginas.irErro("/admin/perfis", e.getMessage());
        }
    }

    private Response gravarPerfil(Long id, String titulo, String descricao, String ativo, List<String> codigos) {
        try {
            admin.salvarPerfil(id, titulo, descricao, ativo != null, codigos);
            return Paginas.irOk("/admin/perfis", "Perfil de acesso salvo.");
        } catch (RegraException e) {
            return Paginas.irErro(id == null ? "/admin/perfis/novo" : "/admin/perfis/" + id, e.getMessage());
        }
    }

    /** Matriz módulo -> tipo de registro -> ação, como na tela do protótipo. */
    private String telaPerfil(Perfil p, String acao) {
        Map<String, LinhaMatriz> linhas = new LinkedHashMap<>();
        for (Modulo m : Modulo.<Modulo>list("order by ordem")) {
            for (Permissao perm : Permissao.<Permissao>list("modulo = ?1 order by codigo", m.codigo)) {
                if (perm.restritaFornecedor) {
                    continue; // nunca oferecida ao cliente
                }
                LinhaMatriz linha = linhas.computeIfAbsent(m.codigo + "." + perm.tipoRegistro,
                        k -> new LinhaMatriz(m.nome, perm.tipoRegistro, m.ativo));
                linha.celulas.add(new Celula(perm.codigo, perm.acao, perm.rotulo, p.id != null && p.tem(perm.codigo)));
            }
        }
        for (LinhaMatriz l : linhas.values()) {
            l.celulas.sort((a, b) -> Integer.compare(ordemAcao(a.acao), ordemAcao(b.acao)));
        }
        return paginas.de(perfil).data("p", p).data("acao", acao).data("novo", p.id == null)
                .data("linhas", new ArrayList<>(linhas.values())).render();
    }

    private static int ordemAcao(String acao) {
        return List.of("ver", "criar", "editar", "excluir", "gerenciar").indexOf(acao);
    }

    // ---------- trilha ----------

    @GET
    @Path("/trilha")
    public String verTrilha() {
        return paginas.de(trilha).data("registros", Trilha.find("order by id desc").page(0, 200).list()).render();
    }

    // ---------- modelos de tela ----------

    @TemplateData
    public static class Opcao {
        public final String id;
        public final String titulo;
        public final String descricao;
        public final boolean marcado;
        /** Nome do grupo no provedor quando a participação é governada por ele; senão, vazio. */
        public final String provedor;

        Opcao(String id, String titulo, String descricao, boolean marcado) {
            this(id, titulo, descricao, marcado, null);
        }

        Opcao(String id, String titulo, String descricao, boolean marcado, String provedor) {
            this.id = id;
            this.titulo = titulo;
            this.descricao = descricao;
            this.marcado = marcado;
            this.provedor = provedor == null ? "" : provedor;
        }
    }

    @TemplateData
    public static class LinhaGrupo {
        public final Grupo grupo;
        public final String resumo;
        public final long usuarios;

        LinhaGrupo(Grupo grupo, String resumo, long usuarios) {
            this.grupo = grupo;
            this.resumo = resumo;
            this.usuarios = usuarios;
        }
    }

    @TemplateData
    public static class LinhaMatriz {
        public final String modulo;
        public final String tipoRegistro;
        public final boolean moduloAtivo;
        public final List<Celula> celulas = new ArrayList<>();

        LinhaMatriz(String modulo, String tipoRegistro, boolean moduloAtivo) {
            this.modulo = modulo;
            this.tipoRegistro = tipoRegistro;
            this.moduloAtivo = moduloAtivo;
        }
    }

    @TemplateData
    public static class Celula {
        public final String codigo;
        public final String acao;
        public final String rotulo;
        public final boolean marcado;

        Celula(String codigo, String acao, String rotulo, boolean marcado) {
            this.codigo = codigo;
            this.acao = acao;
            this.rotulo = rotulo;
            this.marcado = marcado;
        }
    }
}
