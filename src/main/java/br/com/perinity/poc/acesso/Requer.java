package br.com.perinity.poc.acesso;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Permissão exigida por um endpoint. A checagem é feita no servidor, antes do método rodar. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface Requer {
    /** Código da permissão, por exemplo "clientes.cliente.criar". */
    String value();

    /** Feature flag de que a operação depende (opcional). */
    String flag() default "";
}
