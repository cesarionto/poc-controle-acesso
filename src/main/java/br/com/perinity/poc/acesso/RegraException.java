package br.com.perinity.poc.acesso;

/** Regra de negócio violada. Por ser RuntimeException, desfaz a transação em curso. */
public class RegraException extends RuntimeException {
    public RegraException(String mensagem) {
        super(mensagem);
    }
}
