package br.com.perinity.poc.web;

import io.quarkus.qute.TemplateExtension;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Formatações usadas nos templates, por exemplo {produto.preco.moeda}. */
@TemplateExtension
public class Extensoes {
    private static final Locale BR = Locale.of("pt", "BR");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    static String moeda(BigDecimal valor) {
        return valor == null ? "" : NumberFormat.getCurrencyInstance(BR).format(valor);
    }

    static String dataHora(LocalDateTime quando) {
        return quando == null ? "" : quando.format(DATA);
    }
}
