package br.com.csr.poc.acesso;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Liga a identidade autenticada no Keycloak ao usuário da instalação.
 *
 * O Keycloak responde "quem é" e "de quais grupos do provedor participa". O que a pessoa pode
 * fazer continua decidido aqui, pelo banco: grupo de acesso → perfil → permissão.
 *
 *  - Primeiro acesso: o usuário é criado na hora, a partir do token.
 *  - Grupo de acesso com "nome do grupo no provedor" é governado pelo provedor: a pessoa entra
 *    ou sai dele conforme o token, a cada renovação.
 *  - Grupo sem esse vínculo é manual: só a administração de acessos altera.
 *  - Grupo com permissão restrita ao fornecedor nunca é governado pelo provedor, mesmo que
 *    alguém preencha o vínculo: quem administra o provedor do cliente não pode se promover.
 */
@ApplicationScoped
public class IdentidadeService {

    /** O que interessa do token: nada além disso entra na aplicação. */
    public record Identidade(String sub, String login, String nome, String email, Collection<String> grupos) {
    }

    public record Resultado(Long usuarioId, boolean criado, List<String> entrou, List<String> saiu) {
    }

    @Transactional
    public synchronized Resultado sincronizar(Identidade id) {
        Usuario u = Usuario.find("subProvedor", id.sub()).firstResult();
        if (u == null) {
            // Pré-cadastro: a administração pode registrar o login antes do primeiro acesso.
            u = Usuario.find("login = ?1 and subProvedor is null", id.login()).firstResult();
        }
        boolean criado = false;
        if (u == null) {
            u = new Usuario();
            u.ativo = true;
            criado = true;
        }
        u.subProvedor = id.sub();
        u.login = id.login();
        u.nome = id.nome() == null || id.nome().isBlank() ? id.login() : id.nome();
        u.email = id.email();
        u.ultimoAcesso = LocalDateTime.now();

        Set<String> doProvedor = new HashSet<>();
        for (String g : id.grupos()) {
            doProvedor.add(g.startsWith("/") ? g.substring(g.lastIndexOf('/') + 1) : g);
        }
        List<String> entrou = new ArrayList<>();
        List<String> saiu = new ArrayList<>();
        for (Grupo g : Grupo.<Grupo>listAll()) {
            if (!governadoPeloProvedor(g)) {
                continue;
            }
            boolean deve = doProvedor.contains(g.grupoNoProvedor.trim());
            boolean esta = u.noGrupo(g.id);
            if (deve && !esta) {
                u.grupos.add(g);
                entrou.add(g.titulo);
            } else if (!deve && esta) {
                u.grupos.removeIf(x -> x.id.equals(g.id));
                saiu.add(g.titulo);
            }
        }
        u.persist();
        return new Resultado(u.id, criado, entrou, saiu);
    }

    public static boolean governadoPeloProvedor(Grupo g) {
        return g.grupoNoProvedor != null && !g.grupoNoProvedor.isBlank() && !AdminService.restrito(g);
    }
}
