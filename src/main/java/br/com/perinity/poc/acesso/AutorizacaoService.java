package br.com.perinity.poc.acesso;

import br.com.perinity.poc.acesso.Decisao.Motivo;
import br.com.perinity.poc.acesso.Decisao.Origem;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Ponto único de decisão. Telas, endpoints e a assistente chamam o mesmo método,
 * e tudo o que ele consulta está no banco.
 *
 * Cadeia (para na primeira que falhar):
 *   1. identidade   usuário existe e está ativo
 *   2. módulo       o módulo da permissão está ligado na instalação
 *   3. flag         a funcionalidade de que a operação depende está liberada e ligada
 *   4. assistente   se o pedido vem da assistente, ela está habilitada
 *   5. permissão    algum grupo ativo do usuário tem um perfil ativo com a permissão
 *   6. escopo       o alcance vem do Acesso dos grupos que concederam a permissão
 */
@ApplicationScoped
public class AutorizacaoService {

    @Inject
    TrilhaService trilha;

    /** Avalia sem registrar na trilha (usado para montar menus e o catálogo da assistente). */
    public Decisao avaliar(Usuario u, String codigoPermissao, String flag, Origem origem) {
        if (u == null || !u.ativo) {
            return Decisao.negar(Motivo.IDENTIDADE, "Usuário inexistente ou inativo.");
        }
        Permissao p = Permissao.findById(codigoPermissao);
        if (p == null) {
            return Decisao.negar(Motivo.PERMISSAO_INEXISTENTE, "Permissão fora do catálogo.");
        }
        Modulo m = Modulo.findById(p.modulo);
        if (m == null || !m.ativo) {
            return Decisao.negar(Motivo.MODULO_DESLIGADO, "Este módulo não está habilitado nesta instalação.");
        }
        if (flag != null && !flag.isBlank() && !flagLigada(flag)) {
            return Decisao.negar(Motivo.FUNCIONALIDADE_DESLIGADA, "Esta funcionalidade não está liberada.");
        }
        if (origem == Origem.PESSOA_COM_AUDARA && !flagLigada(Funcionalidade.ASSISTENTE_CHAT.codigo)) {
            return Decisao.negar(Motivo.ASSISTENTE_DESLIGADA, "A assistente não está habilitada.");
        }
        List<Grupo> concedentes = new ArrayList<>();
        for (Grupo g : u.grupos) {
            if (g.ativo && g.perfis.stream().anyMatch(pf -> pf.ativo && pf.tem(codigoPermissao))) {
                concedentes.add(g);
            }
        }
        if (concedentes.isEmpty()) {
            return Decisao.negar(Motivo.SEM_PERMISSAO, "Você não tem permissão para esta ação.");
        }
        // A permissão vale dentro do Acesso do grupo que a concedeu; grupos diferentes somam.
        boolean somenteProprios = concedentes.stream().allMatch(g -> g.somenteProprios);
        return new Decisao(true, Motivo.PERMITIDO, "", somenteProprios);
    }

    /** Avalia e registra: negativas sempre; permissões concedidas quando alteram dados ou vêm da assistente. */
    public Decisao decidir(Usuario u, String codigoPermissao, String flag, Origem origem, String recurso) {
        Decisao d = avaliar(u, codigoPermissao, flag, origem);
        boolean leitura = codigoPermissao.endsWith(".ver");
        if (!d.permitido() || !leitura || origem != Origem.PESSOA) {
            trilha.registrar(u == null ? "(anônimo)" : u.login, origem.name(), codigoPermissao, recurso,
                    d.permitido(), d.motivo().name());
        }
        return d;
    }

    public Decisao decidir(Usuario u, String codigoPermissao, Origem origem, String recurso) {
        return decidir(u, codigoPermissao, null, origem, recurso);
    }

    /** Segunda metade do escopo: o registro em questão está dentro do alcance? */
    public Decisao conferirDono(Usuario u, Decisao d, Long donoId, String codigoPermissao, Origem origem, String recurso) {
        if (d.permitido() && d.somenteProprios() && (donoId == null || !donoId.equals(u.id))) {
            trilha.registrar(u.login, origem.name(), codigoPermissao, recurso, false, Motivo.FORA_DO_ESCOPO.name());
            return Decisao.negar(Motivo.FORA_DO_ESCOPO, "Este registro está fora do seu alcance.");
        }
        return d;
    }

    public boolean flagLigada(String codigo) {
        Funcionalidade f = Funcionalidade.porCodigo(codigo);
        if (f == null || !f.estagio.podeLigar) {
            return false; // não homologada nunca aparece, independentemente do que estiver no banco
        }
        Modulo m = Modulo.findById(f.modulo);
        if (m == null || !m.ativo) {
            return false;
        }
        FuncionalidadeEstado e = FuncionalidadeEstado.findById(codigo);
        return e != null && e.ligada;
    }

    /** Permissões que o usuário tem de fato agora (já descontando módulos desligados). */
    public Set<String> permissoesEfetivas(Usuario u) {
        Set<String> r = new TreeSet<>();
        if (u == null || !u.ativo) {
            return r;
        }
        Set<String> modulosAtivos = new TreeSet<>();
        for (Modulo m : Modulo.<Modulo>listAll()) {
            if (m.ativo) {
                modulosAtivos.add(m.codigo);
            }
        }
        for (Grupo g : u.grupos) {
            if (!g.ativo) {
                continue;
            }
            for (Perfil pf : g.perfis) {
                if (!pf.ativo) {
                    continue;
                }
                for (Permissao p : pf.permissoes) {
                    if (modulosAtivos.contains(p.modulo)) {
                        r.add(p.codigo);
                    }
                }
            }
        }
        return r;
    }

    /** "Por que a pessoa pode": cada permissão com o grupo e o perfil que a concedem. */
    public List<Explicacao> explicar(Usuario u) {
        List<Explicacao> r = new ArrayList<>();
        for (Grupo g : u.grupos) {
            for (Perfil pf : g.perfis) {
                for (Permissao p : pf.permissoes) {
                    Modulo m = Modulo.findById(p.modulo);
                    String estado;
                    if (!u.ativo) {
                        estado = "Sem efeito: usuário inativo";
                    } else if (!g.ativo) {
                        estado = "Sem efeito: grupo inativo";
                    } else if (!pf.ativo) {
                        estado = "Sem efeito: perfil inativo";
                    } else if (m == null || !m.ativo) {
                        estado = "Sem efeito: módulo desligado";
                    } else {
                        estado = g.somenteProprios ? "Vale só para registros próprios" : "Vale para todos os registros";
                    }
                    r.add(new Explicacao(p.codigo, g.titulo, pf.titulo, estado));
                }
            }
        }
        r.sort((a, b) -> a.permissao.compareTo(b.permissao));
        return r;
    }

    public static class Explicacao {
        public final String permissao;
        public final String grupo;
        public final String perfil;
        public final String estado;

        Explicacao(String permissao, String grupo, String perfil, String estado) {
            this.permissao = permissao;
            this.grupo = grupo;
            this.perfil = perfil;
            this.estado = estado;
        }
    }
}
