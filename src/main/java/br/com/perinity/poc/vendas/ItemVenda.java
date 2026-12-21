package br.com.perinity.poc.vendas;

import br.com.perinity.poc.produtos.Produto;
import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;

@Entity
public class ItemVenda extends PanacheEntity {
    @ManyToOne(optional = false)
    public Venda venda;
    @ManyToOne(optional = false)
    public Produto produto;
    public int quantidade;
    @Column(precision = 12, scale = 2)
    public BigDecimal precoUnitario;

    public BigDecimal subtotal() {
        return precoUnitario.multiply(BigDecimal.valueOf(quantidade));
    }
}
