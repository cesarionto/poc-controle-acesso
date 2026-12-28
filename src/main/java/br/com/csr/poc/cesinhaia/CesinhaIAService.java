package br.com.csr.poc.cesinhaia;

import br.com.csr.poc.acesso.AutorizacaoService;
import br.com.csr.poc.acesso.Decisao;
import br.com.csr.poc.acesso.Decisao.Origem;
import br.com.csr.poc.acesso.RegraException;
import br.com.csr.poc.acesso.Usuario;
import br.com.csr.poc.cesinhaia.Ferramenta.Efeito;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Um turno da assistente.
 *
 *  1. O servidor monta o contexto a partir da sessão e filtra o catálogo de ferramentas.
 *  2. O modelo pede uma ferramenta; quem executa é este serviço, depois de consultar a
 *     mesma autorização das telas, com a identidade da pessoa.
 *  3. Leitura: roda com o filtro de escopo da decisão. Escrita: vira cartão de aprovação;
 *     só grava quando a pessoa confirma, e a autorização é conferida de novo.
 *
 * O texto do prompt não é barreira: mesmo que o modelo "tente", a chamada é negada aqui.
 */
@ApplicationScoped
public class CesinhaIAService {

    private static final int MAX_VOLTAS = 6;
    private static final int MAX_HISTORICO = 60;

    public static class Resposta {
        public String texto;
        public List<CartaoAprovacao> propostas = new ArrayList<>();
        public List<Passo> passos = new ArrayList<>();
    }

    /** Passo a passo do turno em andamento, lido pela tela enquanto a resposta não chega. */
    private static class Turno {
        final String id;
        final List<Passo> passos = new CopyOnWriteArrayList<>();
        /** O que está em andamento agora (a chamada que ainda não terminou). */
        volatile String agora = "";

        Turno(String id) {
            this.id = id;
        }

        void add(String tipo, String situacao, String resumo, Long ms, String detalhe) {
            Passo p = new Passo(tipo, situacao, resumo, ms, detalhe);
            p.n = passos.size() + 1;
            passos.add(p);
        }
    }

    private static class Proposta {
        Long usuarioId;
        Ferramenta ferramenta;
        JsonNode args;
        String titulo;
    }

    @Inject
    GeminiClient gemini;
    @Inject
    CatalogoFerramentas catalogo;
    @Inject
    AutorizacaoService autorizacao;
    @Inject
    ObjectMapper json;

    private final Map<String, ArrayNode> historicos = new ConcurrentHashMap<>();
    private final Map<String, Proposta> propostas = new ConcurrentHashMap<>();
    private final Map<String, Turno> turnos = new ConcurrentHashMap<>();

    /** Passos do turno informado a partir do número "desde"; vazio se o turno não é o atual da sessão. */
    public List<Passo> passos(String sessao, String turnoId, int desde) {
        Turno t = turnos.get(sessao);
        if (t == null || turnoId == null || !t.id.equals(turnoId)) {
            return List.of();
        }
        List<Passo> r = new ArrayList<>();
        for (Passo p : t.passos) {
            if (p.n > desde) {
                r.add(p);
            }
        }
        return r;
    }

    public String agora(String sessao, String turnoId) {
        Turno t = turnos.get(sessao);
        return t == null || turnoId == null || !t.id.equals(turnoId) ? "" : t.agora;
    }

    private Turno abrirTurno(String sessao, String turnoId) {
        Turno t = new Turno(turnoId == null || turnoId.isBlank() ? UUID.randomUUID().toString() : turnoId);
        turnos.put(sessao, t);
        return t;
    }

    public Resposta conversar(Usuario u, String sessao, String texto, String turnoId) {
        Turno turno = abrirTurno(sessao, turnoId);
        long inicioTurno = System.currentTimeMillis();
        Resposta r = conversar(u, sessao, texto, turno);
        boolean falhou = turno.passos.stream().anyMatch(p -> "gemini".equals(p.tipo) && "erro".equals(p.situacao))
                && r.propostas.isEmpty() && turno.passos.stream().noneMatch(p -> "gemini".equals(p.tipo) && "ok".equals(p.situacao));
        long total = System.currentTimeMillis() - inicioTurno;
        turno.add("resposta", falhou ? "erro" : "ok", falhou ? "Resposta · não foi possível concluir" : "Resposta · pronta",
                total, "Tempo total do turno: " + total + " ms\nPassos: " + turno.passos.size()
                        + "\nCartões de aprovação gerados: " + r.propostas.size());
        r.passos = new ArrayList<>(turno.passos);
        return r;
    }

    private Resposta conversar(Usuario u, String sessao, String texto, Turno turno) {
        ArrayNode contents = historicos.computeIfAbsent(sessao, k -> json.createArrayNode());
        if (contents.size() > MAX_HISTORICO) {
            contents.removeAll();
        }
        int inicio = contents.size();
        contents.addObject().put("role", "user").putArray("parts").addObject().put("text", texto);

        long t0 = System.currentTimeMillis();
        List<Ferramenta> disponiveis = catalogo.disponiveis(u);
        turno.add("contexto", "info", "Contexto · " + u.login + " · " + disponiveis.size() + " de " + catalogo.todas().size()
                + " ferramentas liberadas", System.currentTimeMillis() - t0, detalheContexto(u, disponiveis));
        Resposta r = new Resposta();
        Decisao bloqueio = bloqueioEvidente(u, texto, disponiveis, turno);
        if (bloqueio != null) {
            // Pedido que só depende do que a pessoa não alcança: resposta padrão, sem acionar o Gemini.
            contents.remove(contents.size() - 1);
            r.texto = bloqueio.mensagem();
            return r;
        }
        try {
            for (int volta = 0; volta < MAX_VOLTAS; volta++) {
                final int mensagens = contents.size();
                turno.agora = "chamando o Gemini…";
                JsonNode content = gemini.gerar(instrucao(u, disponiveis), contents, disponiveis,
                        (url, modelo, status, ms, erro, resp) -> turno.add("gemini", erro == null ? "ok" : "erro",
                                "Gemini · POST …/" + modelo + ":generateContent · " + (status > 0 ? status : "sem resposta"),
                                ms, detalheGemini(url, mensagens, disponiveis, status, ms, erro, resp)));
                contents.add(content);
                turno.agora = "conferindo o acesso e executando…";

                ArrayNode respostas = json.createArrayNode();
                StringBuilder fala = new StringBuilder();
                for (JsonNode parte : content.path("parts")) {
                    if (parte.has("functionCall")) {
                        JsonNode chamada = parte.get("functionCall");
                        Object resultado = executar(u, chamada.path("name").asText(), chamada.path("args"), r, turno);
                        ObjectNode fr = respostas.addObject().putObject("functionResponse");
                        fr.put("name", chamada.path("name").asText());
                        if (chamada.has("id")) {
                            fr.set("id", chamada.get("id"));
                        }
                        fr.set("response", json.valueToTree(resultado));
                    } else if (parte.has("text") && !parte.path("thought").asBoolean(false)) {
                        fala.append(parte.get("text").asText());
                    }
                }
                if (respostas.isEmpty()) {
                    r.texto = fala.toString().isBlank() ? "(sem resposta)" : fala.toString();
                    return r;
                }
                contents.addObject().put("role", "user").set("parts", respostas);
            }
            r.texto = "Não consegui concluir em poucas etapas. Pode reformular o pedido?";
            return r;
        } catch (GeminiClient.GeminiException e) {
            // Desfaz o turno incompleto para o histórico continuar válido.
            while (contents.size() > inicio) {
                contents.remove(contents.size() - 1);
            }
            r.texto = e.getMessage();
            r.propostas.clear();
            return r;
        }
    }

    /** A decisão de verdade: feita em cada chamada, com a identidade da pessoa. */
    private Object executar(Usuario u, String nome, JsonNode args, Resposta r, Turno turno) {
        Ferramenta f = catalogo.porNome(nome);
        if (f == null) {
            turno.add("ferramenta", "erro", "Ferramenta · " + nome + " · não existe", null,
                    "O modelo pediu uma ferramenta que não está no catálogo. Nada foi executado.");
            return Map.of("erro", "ferramenta_inexistente");
        }
        long t0 = System.currentTimeMillis();
        Decisao d = autorizacao.decidir(u, f.permissao, null, Origem.PESSOA_COM_CESINHAIA, "assistente: " + f.nome);
        turno.add("acesso", d.permitido() ? "ok" : "negado", "Acesso · " + f.permissao + " → " + rotulo(d),
                System.currentTimeMillis() - t0, detalheAcesso(u, f, d, "assistente: " + f.nome));
        if (!d.permitido()) {
            return Map.of("erro", "sem_acesso", "mensagem", "A pessoa não tem acesso a esta operação.");
        }
        if (f.efeito == Efeito.ESCRITA) {
            Proposta p = new Proposta();
            p.usuarioId = u.id;
            p.ferramenta = f;
            p.args = args.deepCopy();
            CartaoAprovacao cartao = f.resumo.montar(args);
            cartao.id = UUID.randomUUID().toString();
            p.titulo = cartao.titulo;
            propostas.put(cartao.id, p);
            r.propostas.add(cartao);
            turno.add("cartao", "info", "Cartão · " + cartao.titulo + " · aguardando a sua confirmação", null,
                    "Ferramenta: " + f.nome + " (escrita)\nArgumentos pedidos pelo modelo:\n" + bonito(args)
                            + "\n\nNada foi gravado. A gravação só acontece se você confirmar, e a permissão "
                            + f.permissao + " é conferida de novo nesse momento.");
            return Map.of("situacao", "aguardando_aprovacao", "mensagem",
                    "Nada foi gravado. Um cartão de aprovação foi mostrado para a pessoa confirmar ou cancelar.");
        }
        t0 = System.currentTimeMillis();
        try {
            Object resultado = f.execucao.rodar(u, args, d);
            turno.add("ferramenta", "ok", "Ferramenta · " + f.nome + " · " + tamanho(resultado),
                    System.currentTimeMillis() - t0, "Consulta interna (não é chamada HTTP): " + f.nome
                            + "\nArgumentos:\n" + bonito(args) + "\n\nResultado devolvido ao modelo:\n" + bonito(resultado));
            return resultado;
        } catch (RuntimeException e) {
            turno.add("ferramenta", "erro", "Ferramenta · " + f.nome + " · falhou", System.currentTimeMillis() - t0,
                    "Argumentos:\n" + bonito(args) + "\n\nErro: " + e.getMessage());
            return Map.of("erro", "falha", "mensagem", String.valueOf(e.getMessage()));
        }
    }

    /** Grava a proposta aprovada. A autorização é conferida de novo: pode ter mudado desde a proposta. */
    @Transactional
    public String confirmar(Usuario u, String sessao, String id, String turnoId) {
        Turno turno = abrirTurno(sessao, turnoId);
        Proposta p = propostas.get(id);
        if (p == null || !p.usuarioId.equals(u.id)) {
            turno.add("cartao", "negado", "Cartão · proposta não encontrada ou já tratada", null,
                    "A proposta não existe mais, já foi confirmada ou cancelada, ou pertence a outra pessoa. Nada foi gravado.");
            throw new RegraException("Proposta não encontrada ou já tratada.");
        }
        propostas.remove(id);
        long t0 = System.currentTimeMillis();
        Decisao d = autorizacao.decidir(u, p.ferramenta.permissao, null, Origem.PESSOA_COM_CESINHAIA,
                "aprovação: " + p.ferramenta.nome);
        turno.add("acesso", d.permitido() ? "ok" : "negado", "Acesso · " + p.ferramenta.permissao + " → " + rotulo(d)
                + " (conferido de novo)", System.currentTimeMillis() - t0,
                detalheAcesso(u, p.ferramenta, d, "aprovação: " + p.ferramenta.nome));
        if (!d.permitido()) {
            throw new RegraException(d.mensagem());
        }
        t0 = System.currentTimeMillis();
        String resultado;
        try {
            resultado = String.valueOf(p.ferramenta.execucao.rodar(u, p.args, d));
        } catch (RuntimeException e) {
            turno.add("gravacao", "erro", "Gravação · " + p.ferramenta.nome + " · não gravado", System.currentTimeMillis() - t0,
                    "Argumentos:\n" + bonito(p.args) + "\n\nErro: " + e.getMessage());
            throw e;
        }
        turno.add("gravacao", "ok", "Gravação · " + p.ferramenta.nome + " · gravado", System.currentTimeMillis() - t0,
                "Argumentos aprovados por você:\n" + bonito(p.args) + "\n\nResultado: " + resultado);
        anotar(sessao, "[Sistema] A pessoa aprovou a proposta \"" + p.titulo + "\". Resultado: " + resultado);
        return resultado;
    }

    public void cancelar(Usuario u, String sessao, String id) {
        Proposta p = propostas.get(id);
        if (p != null && p.usuarioId.equals(u.id)) {
            propostas.remove(id);
            anotar(sessao, "[Sistema] A pessoa cancelou a proposta \"" + p.titulo + "\". Nada foi gravado.");
        }
    }

    public void limpar(String sessao) {
        historicos.remove(sessao);
    }

    /** Palavras que apontam para cada módulo e verbos que indicam gravação (texto já sem acento). */
    private static final Map<String, java.util.regex.Pattern> ASSUNTOS = Map.of(
            "vendas", java.util.regex.Pattern.compile("\\b(venda|vendas|vender|vendi|vendeu|vendo|venderam)\\b"),
            "clientes", java.util.regex.Pattern.compile("\\b(cliente|clientes)\\b"),
            "produtos", java.util.regex.Pattern.compile("\\b(produto|produtos|estoque|estoques)\\b"));
    // Só formas de pedido ("cadastre", "registrar"); particípios como "vendas registradas" são consulta.
    private static final java.util.regex.Pattern GRAVACAO = java.util.regex.Pattern.compile(
            "\\b(cadastre|cadastrar|cadastra|crie|criar|cria|registre|registrar|registra|realize|realizar|realiza|"
                    + "adicione|adicionar|adiciona|inclua|incluir|insira|inserir|lance|lancar|grave|gravar|vender|"
                    + "(faca|fazer|faz|feche|fechar) (uma |a )?(nova )?venda|nov[oa] (cliente|produto|venda))\\b");

    /**
     * Pré-checagem sem modelo: se o pedido fala só de módulos em que a pessoa não alcança o que pediu
     * (módulo desligado ou falta de permissão), devolve a negação. Na dúvida devolve null e o pedido
     * segue para o modelo, que continua sem as ferramentas bloqueadas.
     */
    private Decisao bloqueioEvidente(Usuario u, String texto, List<Ferramenta> disponiveis, Turno turno) {
        String t = java.text.Normalizer.normalize(texto.toLowerCase(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        boolean gravar = GRAVACAO.matcher(t).find();
        Ferramenta negada = null;
        boolean citouModulo = false;
        // Uma venda cita cliente e produto por natureza: se o pedido é gravar uma venda, só Vendas conta.
        boolean soVendas = gravar && ASSUNTOS.get("vendas").matcher(t).find();
        for (Map.Entry<String, java.util.regex.Pattern> a : ASSUNTOS.entrySet()) {
            if (!a.getValue().matcher(t).find() || (soVendas && !a.getKey().equals("vendas"))) {
                continue;
            }
            citouModulo = true;
            Ferramenta precisa = null;
            boolean alcanca = false;
            for (Ferramenta f : catalogo.todas()) {
                if (!f.permissao.startsWith(a.getKey() + ".")) {
                    continue;
                }
                boolean serve = gravar ? f.efeito == Efeito.ESCRITA : f.efeito != Efeito.ESCRITA;
                if (serve) {
                    precisa = f;
                    alcanca |= disponiveis.contains(f);
                }
            }
            if (precisa == null || alcanca) {
                return null; // há algo que a pessoa pode fazer neste assunto: decide o modelo
            }
            negada = precisa;
        }
        if (!citouModulo || negada == null) {
            return null;
        }
        long t0 = System.currentTimeMillis();
        Decisao d = autorizacao.decidir(u, negada.permissao, null, Origem.PESSOA_COM_CESINHAIA,
                "assistente: pré-checagem do pedido");
        if (d.permitido()) {
            return null;
        }
        String mensagem = d.mensagem();
        if (d.motivo() == Decisao.Motivo.MODULO_DESLIGADO) {
            br.com.csr.poc.acesso.Modulo m = br.com.csr.poc.acesso.Modulo.findById(negada.permissao.split("\\.")[0]);
            mensagem = "O módulo " + (m == null ? "" : m.nome + " ") + "não está habilitado nesta instalação.";
        }
        mensagem = "Não é possível atender a este pedido. " + mensagem;
        turno.add("acesso", "negado", "Bloqueio · " + negada.permissao + " → " + rotulo(d) + " · Gemini não acionado",
                System.currentTimeMillis() - t0, "Pré-checagem do pedido, feita no servidor antes de chamar o modelo.\n"
                        + "O pedido fala de um módulo em que você não alcança a operação pedida ("
                        + (gravar ? "gravação" : "consulta") + ").\nPermissão exigida: " + negada.permissao
                        + "\nResultado: " + rotulo(d) + "\nMensagem: " + mensagem
                        + "\nO Gemini não foi acionado e nenhum dado saiu do servidor."
                        + "\nTrilha: registrado com origem PESSOA_COM_CESINHAIA.");
        return new Decisao(false, d.motivo(), mensagem, false);
    }

    public List<Passo> passosDoTurno(String sessao) {
        Turno t = turnos.get(sessao);
        return t == null ? List.of() : new ArrayList<>(t.passos);
    }

    private static String rotulo(Decisao d) {
        if (!d.permitido()) {
            return "negado (" + d.motivo() + ")";
        }
        return d.somenteProprios() ? "permitido (só registros próprios)" : "permitido";
    }

    private String bonito(Object o) {
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    private static String tamanho(Object resultado) {
        if (resultado instanceof Map<?, ?> m) {
            for (Object v : m.values()) {
                if (v instanceof java.util.Collection<?> c) {
                    return c.size() + (c.size() == 1 ? " registro" : " registros");
                }
            }
        }
        return "concluída";
    }

    private String detalheContexto(Usuario u, List<Ferramenta> disponiveis) {
        StringBuilder sb = new StringBuilder();
        sb.append("Identidade: ").append(u.nome).append(" (").append(u.login).append("), tirada da sessão do servidor\n");
        sb.append("Grupos de acesso: ");
        sb.append(String.join(", ", u.grupos.stream().map(g -> g.titulo).sorted().toList())).append("\n\n");
        sb.append("Pré-checagem do catálogo (o modelo só recebe as liberadas):\n");
        for (Ferramenta f : catalogo.todas()) {
            Decisao d = autorizacao.avaliar(u, f.permissao, null, Origem.PESSOA_COM_CESINHAIA);
            sb.append(disponiveis.contains(f) ? "  ✓ " : "  ✗ ").append(f.nome).append(" — exige ").append(f.permissao)
                    .append(" → ").append(rotulo(d)).append("\n");
        }
        return sb.toString();
    }

    private String detalheAcesso(Usuario u, Ferramenta f, Decisao d, String recurso) {
        return "Ponto único de decisão (o mesmo das telas)\n"
                + "Usuário: " + u.login + "\nPermissão exigida: " + f.permissao + "\nFerramenta: " + f.nome
                + " (" + (f.efeito == Efeito.ESCRITA ? "escrita" : "leitura") + ")\n"
                + "Cadeia conferida: identidade → módulo → funcionalidade → assistente → permissão → escopo\n"
                + "Resultado: " + rotulo(d) + (d.mensagem() == null || d.mensagem().isBlank() ? "" : "\nMensagem: " + d.mensagem())
                + "\nTrilha: registrado com origem PESSOA_COM_CESINHAIA, recurso \"" + recurso + "\"";
    }

    private String detalheGemini(String url, int mensagens, List<Ferramenta> disponiveis, int status, long ms, String erro,
            JsonNode content) {
        StringBuilder sb = new StringBuilder();
        sb.append("POST ").append(url).append("\n");
        sb.append("Autenticação: cabeçalho x-goog-api-key (a chave não é exibida)\n");
        sb.append("Enviado: ").append(mensagens).append(" mensagem(ns) do histórico, instrução do sistema e ")
                .append(disponiveis.size()).append(" ferramenta(s)");
        if (!disponiveis.isEmpty()) {
            sb.append(": ").append(String.join(", ", disponiveis.stream().map(f -> f.nome).toList()));
        }
        sb.append("\nResposta: ").append(status > 0 ? "HTTP " + status : "sem resposta").append(" em ").append(ms).append(" ms\n");
        if (erro != null) {
            sb.append("Erro: ").append(erro).append("\nPróximo passo: tentar de novo ou usar um modelo de reserva, se houver.");
            return sb.toString();
        }
        for (JsonNode parte : content.path("parts")) {
            if (parte.has("functionCall")) {
                sb.append("O modelo pediu a ferramenta ").append(parte.path("functionCall").path("name").asText())
                        .append(" com:\n").append(bonito(parte.path("functionCall").path("args"))).append("\n");
            } else if (parte.has("text") && !parte.path("thought").asBoolean(false)) {
                sb.append("O modelo respondeu com texto (").append(parte.get("text").asText().length()).append(" caracteres)\n");
            }
        }
        return sb.toString();
    }

    private void anotar(String sessao, String texto) {
        ArrayNode contents = historicos.get(sessao);
        if (contents != null) {
            contents.addObject().put("role", "user").putArray("parts").addObject().put("text", texto);
            contents.addObject().put("role", "model").putArray("parts").addObject().put("text", "Entendido.");
        }
    }

    private String instrucao(Usuario u, List<Ferramenta> disponiveis) {
        StringBuilder sb = new StringBuilder();
        sb.append("Você é a CesinhaIA, assistente de um sistema de gestão com os módulos Clientes, Produtos e Vendas. ");
        sb.append("Responda sempre em português do Brasil, de forma curta e direta. ");
        sb.append("Você atua em nome da pessoa logada (").append(u.nome).append(") e só pode o que ela pode. ");
        sb.append("Use apenas as ferramentas disponíveis para consultar ou propor alterações; nunca invente dados. ");
        sb.append("Gravações nunca são feitas por você: a ferramenta gera um cartão que a pessoa aprova na tela. ");
        sb.append("Depois de propor, diga apenas que o cartão está aguardando a confirmação. ");
        sb.append("Se uma ferramenta devolver sem_acesso, ou se não houver ferramenta para o pedido, diga que a pessoa ");
        sb.append("não tem acesso a essa operação, sem especular sobre os dados. ");
        if (disponiveis.isEmpty()) {
            sb.append("Nesta conversa não há nenhuma ferramenta disponível para esta pessoa. ");
        }
        // O modelo não recebe as ferramentas bloqueadas; sem saber o motivo, ele pediria dados para uma
        // operação que não pode acontecer. Aqui ele fica sabendo o que está fora e por quê.
        StringBuilder fora = new StringBuilder();
        for (Ferramenta f : catalogo.todas()) {
            if (!disponiveis.contains(f)) {
                Decisao d = autorizacao.avaliar(u, f.permissao, null, Origem.PESSOA_COM_CESINHAIA);
                fora.append("\n- ").append(f.descricao).append(" Motivo: ").append(d.mensagem());
            }
        }
        if (fora.length() > 0) {
            sb.append("\nOperações INDISPONÍVEIS para esta pessoa agora:").append(fora);
            sb.append("\nSe o pedido depender de uma operação indisponível, não peça dados, não ofereça alternativa ");
            sb.append("que dependa dela e não diga que vai fazer: responda de imediato que não é possível e informe o motivo acima.");
        }
        return sb.toString();
    }
}
