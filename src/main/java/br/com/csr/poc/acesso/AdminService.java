package br.com.csr.poc.acesso;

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
    @Inject
    ProvedorService provedor;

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

    /**
     * Cria ou altera o usuário. A tela da aplicação é o lugar de trabalho do administrador; a identidade,
     * a senha e a participação nos grupos governados pelo provedor são gravadas no Keycloak a partir daqui.
     */
    @Transactional
    public void salvarUsuario(Usuario ator, Long id, String nome, String login, String email,
            boolean ativo, List<Long> grupoIds, String senha) {
        if (nome == null || nome.isBlank() || login == null || login.isBlank()) {
            throw new RegraException("Informe nome e login.");
        }
        boolean temSenha = senha != null && !senha.isBlank();
        if (temSenha && senha.length() < 8) {
            throw new RegraException("A senha provisória precisa de pelo menos 8 caracteres.");
        }
        Usuario u;
        if (id == null) {
            if (!temSenha || email == null || email.isBlank()) {
                throw new RegraException("Informe o e-mail e uma senha provisória para criar o usuário.");
            }
            u = new Usuario();
        } else {
            u = Usuario.findById(id);
            if (u == null) {
                throw new RegraException("Usuário não encontrado.");
            }
            if (u.subProvedor != null && !u.login.equals(login.trim())) {
                throw new RegraException("O login de quem já tem identidade no Keycloak não pode ser trocado aqui.");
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
        // Usuário só recebe permissão por grupo. Grupo restrito ao fornecedor só é mexido pelo time
        // CSR Software e Consultoria; para os demais, vale o que veio marcado na tela.
        boolean fornecedor = ehFornecedor(ator);
        Set<Long> marcados = grupoIds == null ? Set.of() : new HashSet<>(grupoIds);
        Set<Grupo> novos = new HashSet<>();
        Set<String> governados = new HashSet<>();
        Set<String> desejados = new HashSet<>();
        for (Grupo g : Grupo.<Grupo>listAll()) {
            boolean deve = restrito(g) && !fornecedor ? u.noGrupo(g.id) : marcados.contains(g.id);
            if (deve) {
                novos.add(g);
            }
            if (IdentidadeService.governadoPeloProvedor(g)) {
                governados.add(g.grupoNoProvedor.trim());
                if (deve) {
                    desejados.add(g.grupoNoProvedor.trim());
                }
            }
        }
        Set<Grupo> antes = new HashSet<>(u.grupos);
        boolean mudouNoProvedor = governados.stream()
                .anyMatch(n -> desejados.contains(n) != antes.stream().anyMatch(
                        g -> IdentidadeService.governadoPeloProvedor(g) && n.equals(g.grupoNoProvedor.trim())));
        u.grupos.clear();
        u.grupos.addAll(novos);
        u.persist();
        Usuario.flush();
        garantirAdministrador();

        // Por último, o Keycloak: se ele recusar, a RegraException desfaz o que foi gravado aqui.
        if (u.subProvedor == null) {
            String sub = provedor.buscarPorLogin(u.login);
            if (sub == null && temSenha) {
                sub = provedor.criarUsuario(u.login, u.nome, u.email, senha);
                temSenha = false;
            }
            if (sub == null && !desejados.isEmpty()) {
                throw new RegraException("Este login ainda não existe no Keycloak: informe uma senha provisória para criá-lo.");
            }
            u.subProvedor = sub;
        }
        if (u.subProvedor != null) {
            if (temSenha) {
                provedor.definirSenha(u.subProvedor, senha);
            }
            if (id == null || mudouNoProvedor) {
                provedor.ajustarGrupos(u.subProvedor, governados, desejados);
            }
        }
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
        g.grupoNoProvedor = grupoNoProvedor == null || grupoNoProvedor.isBlank() ? null : grupoNoProvedor.trim();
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
        if (g.grupoNoProvedor != null) {
            if (restrito(g)) {
                throw new RegraException("Grupo com permissão restrita ao fornecedor não pode ser governado pelo provedor "
                        + "de identidade: deixe o nome do grupo no provedor em branco.");
            }
            Grupo outro = Grupo.find("grupoNoProvedor", g.grupoNoProvedor).firstResult();
            if (outro != null && !outro.id.equals(g.id)) {
                throw new RegraException("O grupo do provedor \"" + g.grupoNoProvedor + "\" já está ligado ao grupo \""
                        + outro.titulo + "\".");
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

    /**
     * Sempre precisa existir um caminho para administrar os acessos: um usuário ativo com a permissão
     * ou um grupo governado pelo provedor que a conceda (quem entra nele pelo Keycloak vira administrador).
     */
    private void garantirAdministrador() {
        for (Usuario u : Usuario.<Usuario>listAll()) {
            if (autorizacao.permissoesEfetivas(u).contains(Seed.ADMIN_ACESSO)) {
                return;
            }
        }
        for (Grupo g : Grupo.<Grupo>listAll()) {
            if (g.ativo && IdentidadeService.governadoPeloProvedor(g) && g.perfis.stream().anyMatch(
                    p -> p.ativo && p.permissoes.stream().anyMatch(x -> x.codigo.equals(Seed.ADMIN_ACESSO)))) {
                return;
            }
        }
        throw new RegraException("Operação recusada: o sistema ficaria sem nenhum administrador ativo.");
    }
}
