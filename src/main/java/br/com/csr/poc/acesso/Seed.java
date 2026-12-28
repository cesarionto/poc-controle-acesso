package br.com.csr.poc.acesso;

import br.com.csr.poc.clientes.Cliente;
import br.com.csr.poc.produtos.Produto;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Carga inicial: catálogo, módulos, flags, perfis, grupos e o administrador. */
@ApplicationScoped
public class Seed {

    public static final String ADMIN_ACESSO = "ambiente.acesso.gerenciar";
    public static final String PLATAFORMA = "plataforma.modulo.gerenciar";

    /** Login (no Keycloak) de quem opera a instalação pelo fornecedor. */
    @ConfigProperty(name = "poc.operador.login")
    String operadorLogin;

    @Transactional
    void aoIniciar(@Observes StartupEvent e) {
        if (Modulo.count() > 0) {
            return;
        }
        modulo("ambiente", "Ambiente", "Base do sistema: administração de acessos.", true, null, "/admin/usuarios", ADMIN_ACESSO, 0);
        modulo("plataforma", "Plataforma", "Operação CSR Software e Consultoria: módulos e funcionalidades.", true, null, null, PLATAFORMA, 1);
        modulo("clientes", "Clientes", "Cadastro de clientes.", false, null, "/clientes", "clientes.cliente.ver", 2);
        modulo("produtos", "Produtos", "Cadastro de produtos e estoque.", false, null, "/produtos", "produtos.produto.ver", 3);
        modulo("vendas", "Vendas", "Registro de vendas com baixa de estoque.", false, "clientes,produtos", "/vendas", "vendas.venda.ver", 4);

        for (Funcionalidade f : Funcionalidade.values()) {
            FuncionalidadeEstado fe = new FuncionalidadeEstado();
            fe.codigo = f.codigo;
            fe.ligada = f.ligadaNaInstalacao;
            fe.persist();
        }

        new Permissao("ambiente", "acesso", "gerenciar", "Gerenciar usuários, grupos e perfis", false).persist();
        new Permissao("plataforma", "modulo", "gerenciar", "Ligar e desligar módulos e funcionalidades", true).persist();
        for (String[] t : List.of(new String[] {"clientes", "cliente"}, new String[] {"produtos", "produto"},
                new String[] {"vendas", "venda"})) {
            new Permissao(t[0], t[1], "ver", "Ver", false).persist();
            new Permissao(t[0], t[1], "criar", "Criar", false).persist();
            new Permissao(t[0], t[1], "editar", "Editar", false).persist();
            new Permissao(t[0], t[1], "excluir", "Excluir", false).persist();
        }

        Perfil administrador = perfil("Administrador", "Acesso total aos módulos e à administração de acessos.", true);
        for (Permissao p : Permissao.<Permissao>listAll()) {
            if (!p.restritaFornecedor) {
                administrador.permissoes.add(p);
            }
        }
        Perfil operador = perfil("Operador CSR Software e Consultoria", "Permissões restritas ao fornecedor.", true);
        operador.permissoes.add(Permissao.findById(PLATAFORMA));

        Perfil vendedor = perfil("Vendedor", "Realiza e consulta vendas; consulta clientes e produtos.", false);
        for (String c : List.of("vendas.venda.ver", "vendas.venda.criar", "clientes.cliente.ver", "produtos.produto.ver")) {
            vendedor.permissoes.add(Permissao.findById(c));
        }
        Perfil repositor = perfil("Repositor", "Controle completo do cadastro de produtos.", false);
        for (String a : List.of("ver", "criar", "editar", "excluir")) {
            repositor.permissoes.add(Permissao.findById("produtos.produto." + a));
        }

        Grupo administradores = grupo("Administradores", "Administração do sistema no cliente.", "sistema-de-cesinha-administradores", false, administrador);
        Grupo csr = grupo("Administrador CSR Software e Consultoria SISTEMA DE CESINHA", "Time CSR Software e Consultoria: operação da instalação.", null, false, operador);
        grupo("Vendedores", "Equipe de vendas. Cada pessoa vê as próprias vendas.", "sistema-de-cesinha-vendedores", true, vendedor);
        grupo("Repositores", "Equipe de estoque.", "sistema-de-cesinha-repositores", false, repositor);

        // Pré-cadastro do operador: sem senha (a identidade vem do Keycloak). O grupo restrito ao
        // fornecedor é manual de propósito; o de administradores chega pelo grupo do provedor.
        Usuario adm = new Usuario();
        adm.nome = "Operador (pré-cadastro)";
        adm.login = operadorLogin;
        adm.grupos.add(csr);
        adm.persist();

        cliente("Padaria Sol Nascente", "contato@solnascente.test", "(62) 3000-1001", "12.345.678/0001-90");
        cliente("Marina Duarte", "marina@exemplo.test", "(62) 99000-2002", "123.456.789-09");
        produto("Caderno universitário", "200 folhas, capa dura", "24.90", 40);
        produto("Caneta esferográfica azul", "Caixa com 50 unidades", "39.50", 15);
        produto("Mochila executiva", "Compartimento para notebook de 15 polegadas", "189.00", 6);
    }

    private void modulo(String codigo, String nome, String descricao, boolean fixo, String dependeDe, String rota,
            String entrada, int ordem) {
        Modulo m = new Modulo();
        m.codigo = codigo;
        m.nome = nome;
        m.descricao = descricao;
        m.ativo = true;
        m.fixo = fixo;
        m.dependeDe = dependeDe;
        m.rota = rota;
        m.permissaoEntrada = entrada;
        m.ordem = ordem;
        m.persist();
    }

    private Perfil perfil(String titulo, String descricao, boolean deFabrica) {
        Perfil p = new Perfil();
        p.titulo = titulo;
        p.descricao = descricao;
        p.deFabrica = deFabrica;
        p.persist();
        return p;
    }

    private Grupo grupo(String titulo, String descricao, String provedor, boolean somenteProprios, Perfil perfil) {
        Grupo g = new Grupo();
        g.titulo = titulo;
        g.descricao = descricao;
        g.grupoNoProvedor = provedor;
        g.somenteProprios = somenteProprios;
        g.perfis.add(perfil);
        g.persist();
        return g;
    }

    private void cliente(String nome, String email, String telefone, String doc) {
        Cliente c = new Cliente();
        c.nome = nome;
        c.email = email;
        c.telefone = telefone;
        c.cpfCnpj = doc;
        c.persist();
    }

    private void produto(String nome, String descricao, String preco, int estoque) {
        Produto p = new Produto();
        p.nome = nome;
        p.descricao = descricao;
        p.preco = new BigDecimal(preco);
        p.estoque = estoque;
        p.persist();
    }
}
