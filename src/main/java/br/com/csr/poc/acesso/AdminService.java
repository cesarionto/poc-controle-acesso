package br.com.csr.poc.acesso;

import io.quarkus.elytron.security.common.BcryptUtil;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Gravações da administração de acessos, com as regras do desenho. */
@ApplicationScoped
public class AdminService {

    @Inject
    AutorizacaoService autorizacao;

    /** Perfil com permissão restrita ao fornecedor: só o time CSR Software e Consultoria enxerga e atribui. */
    public static boolean restrito(Perfil p) {
        return p.permissoes.stream().anyMatch(x -> x.restritaFornecedor);
    }

    public static boolean restrito(Grupo g) {
        return g.perfis.stream().anyMatch(AdminService::restrito);
    }

    public boolean ehFornecedor(Usuario ator) {
        return autorizacao.permissoesEfetivas(ator).contains(Seed.PLATAFORMA);
    }

    @Transactional
    public void salvarUsuario(Usuario ator, Long id, String nome, String login, String email, String senha,
            boolean ativo, List<Long> grupoIds) {
        if (nome == null || nome.isBlank() || login == null || login.isBlank()) {
            throw new RegraException("Informe nome e login.");
        }
        Usuario u;
        if (id == null) {
            if (senha == null || senha.length() < 4) {
                throw new RegraException("Defina uma senha com pelo menos 4 caracteres.");
            }
            u = new Usuario();
        } else {
            u = Usuario.findById(id);
            if (u == null) {
                throw new RegraException("Usuário não encontrado.");
            }
        }
        Usuario mesmoLogin = Usuario.find("login", login.trim()).firstResult();
        if (mesmoLogin != null && !mesmoLogin.id.equals(u.id)) {
            throw new RegraException("Já existe um usuário com este login.");
        }
        u.nome = nome.trim();
        u.login = login.trim();
        u.email = email;
        u.ativo = ativo;
        if (senha != null && !senha.isBlank()) {
            u.senhaHash = BcryptUtil.bcryptHash(senha);
        }
        // Usuário só recebe permissão por grupo. Grupos restritos ao fornecedor são preservados
        // quando quem edita não é do time CSR Software e Consultoria.
        boolean fornecedor = ehFornecedor(ator);
        Set<Grupo> novos = new HashSet<>();
        for (Grupo g : u.grupos) {
            if (restrito(g) && !fornecedor) {
                novos.add(g);
            }
        }
        if (grupoIds != null) {
            for (Long gid : grupoIds) {
                Grupo g = Grupo.findById(gid);
                if (g != null && (fornecedor || !restrito(g))) {
                    novos.add(g);
                }
            }
        }
        u.grupos.clear();
        u.grupos.addAll(novos);
        u.persist();
        garantirAdministrador();
    }

    @Transactional
    public void salvarGrupo(Usuario ator, Long id, String titulo, String descricao, String grupoNoProvedor,
            boolean ativo, boolean somenteProprios, List<Long> perfilIds) {
        if (titulo == null || titulo.isBlank()) {
            throw new RegraException("Informe o título do grupo.");
        }
        Grupo g = id == null ? new Grupo() : Grupo.findById(id);
        if (g == null) {
            throw new RegraException("Grupo não encontrado.");
        }
        boolean fornecedor = ehFornecedor(ator);
        if (id != null && restrito(g) && !fornecedor) {
            throw new RegraException("Este grupo é restrito ao time CSR Software e Consultoria.");
        }
        g.titulo = titulo.trim();
        g.descricao = descricao;
        g.grupoNoProvedor = grupoNoProvedor;
        g.ativo = ativo;
        g.somenteProprios = somenteProprios;
        g.perfis.clear();
        if (perfilIds != null) {
            for (Long pid : perfilIds) {
                Perfil p = Perfil.findById(pid);
                if (p != null && (fornecedor || !restrito(p))) {
                    g.perfis.add(p);
                }
            }
        }
        g.persist();
        garantirAdministrador();
    }

    @Transactional
    public void salvarPerfil(Long id, String titulo, String descricao, boolean ativo, List<String> codigos) {
        if (titulo == null || titulo.isBlank()) {
            throw new RegraException("Informe o título do perfil.");
        }
        Perfil p = id == null ? new Perfil() : Perfil.findById(id);
        if (p == null) {
            throw new RegraException("Perfil não encontrado.");
        }
        if (p.deFabrica) {
            throw new RegraException("Perfil de fábrica não é editável. Duplique para ajustar.");
        }
        p.titulo = titulo.trim();
        p.descricao = descricao;
        p.ativo = ativo;
        // Permissões de módulo desligado não são oferecidas na tela, mas continuam no perfil
        // (sem efeito) para voltarem a valer se o módulo for religado.
        Set<Permissao> novas = new HashSet<>();
        for (Permissao atual : p.permissoes) {
            Modulo m = Modulo.findById(atual.modulo);
            if (m == null || !m.ativo) {
                novas.add(atual);
            }
        }
        if (codigos != null) {
            for (String c : codigos) {
                Permissao perm = Permissao.findById(c);
                if (perm == null || perm.restritaFornecedor) {
                    continue; // restrita ao fornecedor nunca entra em perfil do cliente
                }
                Modulo m = Modulo.findById(perm.modulo);
                if (m != null && m.ativo) {
                    novas.add(perm);
                }
            }
        }
        p.permissoes.clear();
        p.permissoes.addAll(novas);
        p.persist();
        garantirAdministrador();
    }

    @Transactional
    public Perfil duplicarPerfil(Long id) {
        Perfil origem = Perfil.findById(id);
        if (origem == null || restrito(origem)) {
            throw new RegraException("Perfil não encontrado.");
        }
        Perfil copia = new Perfil();
        copia.titulo = origem.titulo + " (cópia)";
        copia.descricao = origem.descricao;
        copia.permissoes.addAll(origem.permissoes);
        copia.persist();
        return copia;
    }

    /** Sempre precisa existir ao menos um usuário ativo capaz de administrar os acessos. */
    private void garantirAdministrador() {
        for (Usuario u : Usuario.<Usuario>listAll()) {
            if (autorizacao.permissoesEfetivas(u).contains(Seed.ADMIN_ACESSO)) {
                return;
            }
        }
        throw new RegraException("Operação recusada: o sistema ficaria sem nenhum administrador ativo.");
    }
}
