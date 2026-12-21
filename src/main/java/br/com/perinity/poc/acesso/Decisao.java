package br.com.perinity.poc.acesso;

/**
 * Resposta do serviço de autorização.
 *
 * @param permitido       resultado
 * @param motivo          em que verificação da cadeia a decisão parou
 * @param mensagem        texto para a pessoa
 * @param somenteProprios filtro de escopo: a consulta deve trazer só registros do próprio usuário
 */
public record Decisao(boolean permitido, Motivo motivo, String mensagem, boolean somenteProprios) {

    public enum Motivo {
        PERMITIDO,
        IDENTIDADE,
        PERMISSAO_INEXISTENTE,
        MODULO_DESLIGADO,
        FUNCIONALIDADE_DESLIGADA,
        ASSISTENTE_DESLIGADA,
        SEM_PERMISSAO,
        FORA_DO_ESCOPO
    }

    public enum Origem {
        PESSOA,
        PESSOA_COM_AUDARA
    }

    static Decisao negar(Motivo motivo, String mensagem) {
        return new Decisao(false, motivo, mensagem, false);
    }
}
