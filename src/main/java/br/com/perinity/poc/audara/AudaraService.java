package br.com.perinity.poc.audara;

import br.com.perinity.poc.acesso.AutorizacaoService;
import br.com.perinity.poc.acesso.Decisao;
import br.com.perinity.poc.acesso.Decisao.Origem;
import br.com.perinity.poc.acesso.RegraException;
import br.com.perinity.poc.acesso.Usuario;
import br.com.perinity.poc.audara.Ferramenta.Efeito;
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
public class AudaraService {

    private static final int MAX_VOLTAS = 6;
    private static final int MAX_HISTORICO = 60;

    public static class Resposta {
        public String texto;
        public List<CartaoAprovacao> propostas = new ArrayList<>();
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

    public Resposta conversar(Usuario u, String sessao, String texto) {
        ArrayNode contents = historicos.computeIfAbsent(sessao, k -> json.createArrayNode());
        if (contents.size() > MAX_HISTORICO) {
            contents.removeAll();
        }
        int inicio = contents.size();
        contents.addObject().put("role", "user").putArray("parts").addObject().put("text", texto);

        List<Ferramenta> disponiveis = catalogo.disponiveis(u);
        Resposta r = new Resposta();
        try {
            for (int volta = 0; volta < MAX_VOLTAS; volta++) {
                JsonNode content = gemini.gerar(instrucao(u, disponiveis), contents, disponiveis);
                contents.add(content);

                ArrayNode respostas = json.createArrayNode();
                StringBuilder fala = new StringBuilder();
                for (JsonNode parte : content.path("parts")) {
                    if (parte.has("functionCall")) {
                        JsonNode chamada = parte.get("functionCall");
                        Object resultado = executar(u, chamada.path("name").asText(), chamada.path("args"), r);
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
    private Object executar(Usuario u, String nome, JsonNode args, Resposta r) {
        Ferramenta f = catalogo.porNome(nome);
        if (f == null) {
            return Map.of("erro", "ferramenta_inexistente");
        }
        Decisao d = autorizacao.decidir(u, f.permissao, null, Origem.PESSOA_COM_AUDARA, "assistente: " + f.nome);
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
            return Map.of("situacao", "aguardando_aprovacao", "mensagem",
                    "Nada foi gravado. Um cartão de aprovação foi mostrado para a pessoa confirmar ou cancelar.");
        }
        try {
            return f.execucao.rodar(u, args, d);
        } catch (RuntimeException e) {
            return Map.of("erro", "falha", "mensagem", String.valueOf(e.getMessage()));
        }
    }

    /** Grava a proposta aprovada. A autorização é conferida de novo: pode ter mudado desde a proposta. */
    @Transactional
    public String confirmar(Usuario u, String sessao, String id) {
        Proposta p = propostas.get(id);
        if (p == null || !p.usuarioId.equals(u.id)) {
            throw new RegraException("Proposta não encontrada ou já tratada.");
        }
        propostas.remove(id);
        Decisao d = autorizacao.decidir(u, p.ferramenta.permissao, null, Origem.PESSOA_COM_AUDARA,
                "aprovação: " + p.ferramenta.nome);
        if (!d.permitido()) {
            throw new RegraException(d.mensagem());
        }
        String resultado = String.valueOf(p.ferramenta.execucao.rodar(u, p.args, d));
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

    private void anotar(String sessao, String texto) {
        ArrayNode contents = historicos.get(sessao);
        if (contents != null) {
            contents.addObject().put("role", "user").putArray("parts").addObject().put("text", texto);
            contents.addObject().put("role", "model").putArray("parts").addObject().put("text", "Entendido.");
        }
    }

    private String instrucao(Usuario u, List<Ferramenta> disponiveis) {
        StringBuilder sb = new StringBuilder();
        sb.append("Você é a Audara, assistente de um sistema de gestão com os módulos Clientes, Produtos e Vendas. ");
        sb.append("Responda sempre em português do Brasil, de forma curta e direta. ");
        sb.append("Você atua em nome da pessoa logada (").append(u.nome).append(") e só pode o que ela pode. ");
        sb.append("Use apenas as ferramentas disponíveis para consultar ou propor alterações; nunca invente dados. ");
        sb.append("Gravações nunca são feitas por você: a ferramenta gera um cartão que a pessoa aprova na tela. ");
        sb.append("Depois de propor, diga apenas que o cartão está aguardando a confirmação. ");
        sb.append("Se uma ferramenta devolver sem_acesso, ou se não houver ferramenta para o pedido, diga que a pessoa ");
        sb.append("não tem acesso a essa operação, sem especular sobre os dados. ");
        if (disponiveis.isEmpty()) {
            sb.append("Nesta conversa não há nenhuma ferramenta disponível para esta pessoa.");
        }
        return sb.toString();
    }
}
