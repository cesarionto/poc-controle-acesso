package br.com.perinity.poc.audara;

import java.util.ArrayList;
import java.util.List;

/** O que a pessoa vê antes de autorizar uma gravação proposta pela assistente. */
public class CartaoAprovacao {
    public String id;
    public String titulo;
    public List<String[]> campos = new ArrayList<>();

    public CartaoAprovacao(String titulo) {
        this.titulo = titulo;
    }

    public CartaoAprovacao campo(String rotulo, Object valor) {
        campos.add(new String[] {rotulo, valor == null ? "" : String.valueOf(valor)});
        return this;
    }
}
