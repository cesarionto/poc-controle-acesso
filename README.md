# PoC — Controle de acesso do novo SISTEMA DE CESINHA

Prova de conceito do desenho descrito em "Controle de acesso do novo SISTEMA DE CESINHA: arquitetura global",
em uma aplicação pequena: **Quarkus + Qute + Gemini**, com três módulos (Clientes, Produtos e Vendas).

O que ela valida:

- Cadeia **usuário → grupo de acesso → perfil de acesso → permissão**, com as ações `ver`, `criar`, `editar` e `excluir`.
- Módulos e feature flags **no banco**, ligados por um operador em uma tela oculta, sem servidor de licenças.
- Um **ponto único de decisão** no servidor, usado pelas telas e pela assistente.
- A assistente (CesinhaIA, via Gemini) age **com a identidade da pessoa**: só recebe as ferramentas que ela poderia
  usar, cada chamada é autorizada de novo e toda gravação passa por um **cartão de aprovação**.

## Requisitos

- Java 21 ou superior (testado com Java 25).
- Acesso à internet na primeira execução (dependências Maven e o Tailwind via CDN).
- Uma chave da API do Gemini.

## 1. Configurar a `GEMINI_API_KEY`

A chave é lida **somente** da variável de ambiente; não a coloque em arquivo do projeto.

PowerShell, só para a janela atual:

```powershell
$env:GEMINI_API_KEY = "sua-chave"
```

PowerShell, permanente para o seu usuário (abra um terminal novo depois):

```powershell
setx GEMINI_API_KEY "sua-chave"
```

Linux/macOS:

```bash
export GEMINI_API_KEY="sua-chave"
```

Opcionais:

| Variável | Padrão | Para quê |
|---|---|---|
| `GEMINI_MODEL` | `gemini-3.5-flash-lite` | Modelo principal |
| `GEMINI_FALLBACK_MODELS` | `gemini-3.8-flash,gemini-3.1-flash-lite` | Reservas, tentadas em ordem se o principal devolver 404, 429, 503 ou não responder em 25 s |

Sem a chave a aplicação funciona normalmente; só o chat responde que a chave não está configurada.

## 2. Rodar

Na pasta do projeto:

```powershell
.\mvnw.cmd quarkus:dev
```

(Linux/macOS: `./mvnw quarkus:dev`.)

Ou gerar e rodar o pacote:

```powershell
.\mvnw.cmd -DskipTests package
```

```powershell
java -jar target\quarkus-app\quarkus-run.jar
```

Acesse **http://localhost:8085**. O banco é H2 em memória: os dados voltam ao estado inicial a cada subida.

## 3. Entrar

| Usuário | Senha | O que tem |
|---|---|---|
| `adm` | `murah` | Tudo: os três módulos, a administração de acessos e a tela oculta |

Perfis e grupos que já vêm prontos:

| Grupo de acesso | Perfil | Permissões | Acesso |
|---|---|---|---|
| Administradores | Administrador (de fábrica) | Todas as do cliente | Todos os registros |
| Administrador CSR Software e Consultoria SISTEMA DE CESINHA | Operador CSR Software e Consultoria (de fábrica) | `plataforma.modulo.gerenciar` (restrita ao fornecedor) | — |
| Vendedores | Vendedor | Ver e criar vendas; ver clientes e produtos | Só as próprias vendas |
| Repositores | Repositor | Ver, criar, editar e excluir produtos | Todos os registros |

Para criar um vendedor ou repositor: **Administração → Usuários → Novo usuário** e marque o grupo.
Para marcar ou desmarcar permissões: **Administração → Perfis de acesso → Editar**.

## 4. Tela oculta de módulos e funcionalidades

**URI: `http://localhost:8085/plataforma/modulos`**

Não há link para ela em nenhum menu. Exige a permissão `plataforma.modulo.gerenciar`, restrita ao fornecedor:
na carga inicial só o `adm` a tem (pelo grupo "Administrador CSR Software e Consultoria SISTEMA DE CESINHA"), e ela não é oferecida na tela de perfis.

Nela dá para:

- Ligar e desligar os módulos Clientes, Produtos e Vendas. Vendas depende dos outros dois, e a tela recusa
  uma combinação inconsistente.
- Ligar e desligar funcionalidades (feature flags):

| Flag | Estágio | Efeito |
|---|---|---|
| `assistente.chat` | Homologada (ligada) | Mostra o chat em todas as telas |
| `vendas.desconto` | Homologada (desligada) | Campo de desconto percentual na venda |
| `produtos.exportar_csv` | Em desenvolvimento | Não pode ser ligada; `/produtos/exportar` responde 403 |

## Como o desenho aparece no código

| Conceito | Onde |
|---|---|
| Cadeia de decisão (identidade → módulo → flag → assistente → permissão → escopo) | `acesso/AutorizacaoService.java` |
| Checagem no servidor antes de cada endpoint | `acesso/FiltroAcesso.java` + anotação `@Requer` |
| Modelo de dados | `acesso/Usuario`, `Grupo`, `Perfil`, `Permissao`, `Modulo`, `FuncionalidadeEstado`, `Trilha` |
| Catálogo de flags no código, estado no banco | `acesso/Funcionalidade.java` |
| Regras da administração (sempre um administrador ativo, perfil de fábrica, permissão restrita) | `acesso/AdminService.java` |
| Escopo de dados ("só registros próprios", definido no grupo) | `vendas/VendaResource.java`, `cesinhaia/CatalogoFerramentas.java` |
| Ferramentas da assistente e a permissão que cada uma exige | `cesinhaia/CatalogoFerramentas.java` |
| Turno da assistente, cartão de aprovação e nova checagem na confirmação | `cesinhaia/CesinhaIAService.java` |
| Carga inicial | `acesso/Seed.java` |

Regras que valem a pena testar:

- Esconder o botão é só conveniência. Sem a permissão, o servidor responde 403 mesmo para quem digita a URL.
- Desligar um módulo tira o efeito das permissões dele, mas não as apaga dos perfis; religar devolve o acesso.
- Um vendedor vê só as próprias vendas, na tela e no chat; o administrador vê todas.
- No chat, peça algo que o seu perfil não permite: a assistente diz que você não tem acesso, e a tentativa
  aparece em **Administração → Trilha** com a origem `PESSOA_COM_CESINHAIA`.
- Enquanto a assistente trabalha, o chat mostra uma única linha com a contagem de etapas e o tempo correndo
  ("Passo a passo · 4 etapas · 2,3 s"). Clique nela para ver o que foi feito por baixo dos panos (contexto,
  chamada ao Gemini, verificação de acesso, ferramenta, cartão) e clique em uma etapa para ver o detalhe
  completo. A chave do Gemini nunca aparece ali.

## Simplificações desta PoC

- **Identidade:** login local com senha (hash bcrypt) e sessão em memória. No produto, a identidade vem do Keycloak.
- **Escopo:** um único tipo ("só registros próprios"), aplicado às vendas. O desenho prevê sete tipos.
- **Fora da PoC:** horário de acesso, nível de gestão, visibilidade por campo e classes de dado, segregação de
  funções, checagem de saída da assistente, tokens de integração e SCIM.
- **Administrador:** o `adm` acumula o papel de administrador do cliente e o de operador CSR Software e Consultoria para facilitar
  o teste; no produto são pessoas e grupos diferentes.
- **Segurança de produção:** não há proteção contra CSRF além do cookie `SameSite=Strict`, nem limite de
  tentativas de login. A senha do `adm` está em `application.properties` por ser uma PoC.
