# PoC — Controle de acesso do novo SISTEMA DE CESINHA

Prova de conceito do desenho descrito em "Controle de acesso do novo SISTEMA DE CESINHA: arquitetura global",
em uma aplicação pequena: **Quarkus + Qute + Ollama**, com **PostgreSQL** e autenticação pelo **Keycloak**,
e três módulos (Clientes, Produtos e Vendas).

O que ela valida:

- Cadeia **usuário → grupo de acesso → perfil de acesso → permissão**, com as ações `ver`, `criar`, `editar` e `excluir`.
- Módulos e feature flags **no banco**, ligados por um operador em uma tela oculta, sem servidor de licenças.
- **Keycloak só autentica** e informa os grupos da pessoa; perfis, permissões, módulos e flags ficam no banco
  da aplicação.
- Um **ponto único de decisão** no servidor, usado pelas telas e pela assistente.
- A assistente (CesinhaIA, via Ollama) age **com a identidade da pessoa**: só recebe as ferramentas que ela poderia
  usar, cada chamada é autorizada de novo e toda gravação passa por um **cartão de aprovação**.

## Requisitos

- Java 21 ou superior (testado com Java 25).
- Docker com Compose, para subir o PostgreSQL e o Keycloak.
- Acesso à internet na primeira execução (dependências Maven, imagens Docker e o Tailwind via CDN).
- Uma chave da API do Ollama (ollama.com), com assinatura em dia.

## 1. Configurar a `KEY_OLLAMA`

A chave é lida **somente** da variável de ambiente; não a coloque em arquivo do projeto.

PowerShell, só para a janela atual:

```powershell
$env:KEY_OLLAMA = "sua-chave"
```

PowerShell, permanente para o seu usuário (abra um terminal novo depois):

```powershell
setx KEY_OLLAMA "sua-chave"
```

Linux/macOS:

```bash
export KEY_OLLAMA="sua-chave"
```

Opcionais:

| Variável | Padrão | Para quê |
|---|---|---|
| `OLLAMA_MODEL` | `gpt-oss:120b` | Modelo principal (precisa aceitar ferramentas) |
| `OLLAMA_FALLBACK_MODELS` | `gpt-oss:20b` | Reservas, tentadas em ordem se o principal devolver 404, 429, 5xx ou não responder em 60 s |
| `OLLAMA_BASE_URL` | `https://ollama.com` | Use `http://localhost:11434` para um Ollama na própria máquina (dispensa a chave) |

Sem a chave a aplicação funciona normalmente; só o chat responde que a chave não está configurada.

## 2. Rodar

Primeiro o banco e o Keycloak, na pasta do projeto:

```powershell
docker compose up -d
```

| Serviço | Endereço | Observação |
|---|---|---|
| PostgreSQL 16 | `localhost:5433`, banco, usuário e senha `poc` | Os dados **ficam gravados** entre uma subida e outra |
| Keycloak 26.8 | http://localhost:8180 (console: `admin` / `admin`) | O realm `sistema-de-cesinha` é importado de `keycloak/sistema-de-cesinha-realm.json` |

Espere o Keycloak responder (cerca de 30 s) e suba a aplicação:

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

Acesse **http://localhost:8085**: a aplicação redireciona para a tela de login do Keycloak.

Variáveis opcionais:

| Variável | Padrão | Para quê |
|---|---|---|
| `KEYCLOAK_VERSION` | `26.8` | Versão da imagem do Keycloak no `docker compose` |
| `KEYCLOAK_URL` | `http://localhost:8180` | Endereço do Keycloak (versões anteriores à 17 usam `http://localhost:8180/auth`) |
| `KEYCLOAK_REALM`, `KEYCLOAK_CLIENT_ID`, `KEYCLOAK_CLIENT_SECRET` | os do realm importado | Realm e cliente OIDC |
| `POC_DB_URL`, `POC_DB_USER`, `POC_DB_PASSWORD` | `jdbc:postgresql://localhost:5433/poc`, `poc`, `poc` | Banco |
| `POC_DB_SCHEMA` | `update` | `drop-and-create` recria o banco com a carga inicial |
| `POC_OPERADOR_LOGIN` | `adm` | Login pré-cadastrado como operador do fornecedor |

Para voltar tudo ao estado inicial (apaga os dados do banco e do Keycloak):

```powershell
docker compose down -v
```

## 3. Entrar

Os usuários abaixo existem **no Keycloak** (realm importado). A aplicação não guarda senha.

| Usuário | Senha | Grupo no Keycloak | O que tem na aplicação |
|---|---|---|---|
| `adm` | `murah` | `sistema-de-cesinha-administradores` | Tudo: os três módulos, a administração de acessos e a tela oculta |
| `vendedor`, `vendedor2` | `teste123` | `sistema-de-cesinha-vendedores` | Vê e cria vendas (só as próprias); vê clientes e produtos |
| `repositor` | `teste123` | `sistema-de-cesinha-repositores` | Vê, cria, edita e exclui produtos |
| `novato` | `teste123` | nenhum | Entra, mas não alcança nenhum módulo |
| `espertinho` | `teste123` | `csr-operacao` e vendedores | Só o que o grupo de vendedores dá (ver "Como o Keycloak entra") |

Perfis e grupos que já vêm prontos:

| Grupo de acesso | Grupo no provedor | Perfil | Permissões | Acesso |
|---|---|---|---|---|
| Administradores | `sistema-de-cesinha-administradores` | Administrador (de fábrica) | Todas as do cliente | Todos os registros |
| Administrador CSR Software e Consultoria SISTEMA DE CESINHA | — (nunca vem do provedor) | Operador CSR Software e Consultoria (de fábrica) | `plataforma.modulo.gerenciar` (restrita ao fornecedor) | — |
| Vendedores | `sistema-de-cesinha-vendedores` | Vendedor | Ver e criar vendas; ver clientes e produtos | Só as próprias vendas |
| Repositores | `sistema-de-cesinha-repositores` | Repositor | Ver, criar, editar e excluir produtos | Todos os registros |

Para dar acesso a alguém: **Administração → Usuários → Novo usuário**, informe nome, login, e-mail e uma
senha provisória e marque os grupos. A aplicação cria a pessoa no Keycloak e a coloca nos grupos de lá; no
primeiro acesso o Keycloak obriga a trocar a senha. Também vale criar direto no Keycloak: a pessoa aparece na
aplicação no primeiro login. Para marcar ou desmarcar permissões: **Administração → Perfis de acesso → Editar**.

### Como o Keycloak entra

- **Autenticação:** OpenID Connect, fluxo de código de autorização, com a extensão `quarkus-oidc`. O token traz
  o claim `groups` (mapeador "Group Membership" do cliente, sem o caminho completo).
- **Primeiro acesso:** quem autentica e ainda não existe na aplicação é criado na hora, ligado ao identificador
  `sub` do Keycloak. A trilha registra a entrada e os grupos recebidos (origem `PROVEDOR`).
- **Grupo governado pelo provedor:** grupo de acesso com o campo "Grupo no provedor de identidade" preenchido.
  A participação nele fica no Keycloak e segue o token, a cada login e a cada renovação. Marcar ou desmarcar
  na tela de usuários **grava no Keycloak**; mudar direto no Keycloak também vale. Vários grupos do provedor
  podem casar ao mesmo tempo.
- **Grupo manual:** sem o campo preenchido. O administrador da aplicação concede na tela, e a sincronização
  não mexe nele.
- **Grupo com permissão restrita ao fornecedor nunca é governado pelo provedor.** A tela recusa o vínculo. Sem
  isso, quem administra o provedor de identidade do cliente poderia se colocar no grupo do operador e ligar
  módulo pago. O operador é **pré-cadastrado pelo login** (`POC_OPERADOR_LOGIN`) no grupo restrito.
- **Criar usuário pela aplicação:** a tela chama a API de administração do Keycloak com a conta de serviço do
  próprio cliente (`acesso/ProvedorService.java`): cria a identidade, define a senha provisória e ajusta os
  grupos. A senha nunca é gravada na aplicação. No realm, a conta de serviço tem só os papéis `manage-users`,
  `query-users` e `query-groups`, e o cliente tem o escopo opcional `kc-admin-api`, que o Keycloak 26.8 exige
  para aceitar chamadas à API de administração.
- **Mudança de grupo e desligamento:** o token de acesso do realm vale 60 s. Na renovação, a aplicação recebe os
  grupos novos; se o usuário foi desativado no Keycloak, a renovação falha e a sessão cai.
- **Sessão encerrada no Keycloak** (console de administração ou saída em outra aplicação): o Keycloak avisa a
  aplicação em `/back-channel-logout` e a sessão cai na hora.
- **Desativar na aplicação** barra a pessoa mesmo com login válido no Keycloak.
- **Sair:** `/sair` encerra a sessão da aplicação e a do Keycloak e volta para `/saiu`.

### Versão do Keycloak

Os mesmos 39 cenários de identidade (login, primeiro acesso, grupos, renovação de token, desligamento, saída)
foram executados contra onze versões, com esta aplicação (Quarkus 3.39, `quarkus-oidc`):

| Versão testada | Resultado |
|---|---|
| 26.8.4, 26.7.1, 24.0.5, 23.0.7 | 39 de 39 |
| 22.0.5, 21.1.2, 18.0.2, 17.0.1, 16.1.1, 12.0.4, 11.0.3 | 38 de 39: falha só o aviso imediato de logout |

- **Mínima para a política inteira: Keycloak 23.** Até a 22, o token de logout enviado em
  `/back-channel-logout` vem sem o campo `exp`, e o Quarkus o recusa. O resto funciona, e a sessão encerrada
  no Keycloak cai na renovação do token (até 60 s nesta configuração) em vez de cair na hora.
- **Mínima para o modelo de permissões em si: nenhuma restrição prática** — funcionou desde a 11, porque só
  depende de OIDC e do mapeador de grupos. Versões anteriores à 17 usam o caminho `/auth`
  (`KEYCLOAK_URL=http://localhost:8180/auth`).
- **Recomendada para o produto: a 26.8 ou a mais nova.** Só a versão corrente recebe correção de segurança, e a
  API SCIM nativa (criar e desligar usuário sem depender do primeiro login) é prévia na 26.7 e suportada a
  partir da 26.8. SCIM não foi testado nesta PoC.

Para repetir com outra versão: `docker compose down -v`, depois `$env:KEYCLOAK_VERSION = "23.0.7"` e
`docker compose up -d` (a partir da 18; as anteriores não têm `--import-realm`).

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
| Usuário criado no primeiro acesso e grupos vindos do Keycloak | `acesso/IdentidadeService.java` |
| Criar usuário, senha provisória e grupos no Keycloak a partir da tela | `acesso/ProvedorService.java` |
| Configuração do OIDC, da saída e do aviso de logout | `application.properties` (bloco `quarkus.oidc`) |
| Realm, grupos, usuários e cliente de teste | `keycloak/sistema-de-cesinha-realm.json` |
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
- Quando o pedido no chat é claramente de um módulo desligado ou de algo que o perfil não permite, a resposta
  é uma negativa padrão dada pela própria aplicação, **sem acionar o Ollama** (o passo a passo mostra
  "Ollama não acionado"). Pedidos que ainda têm alguma parte atendível seguem para o modelo.
- No chat, peça algo que o seu perfil não permite: a assistente diz que você não tem acesso, e a tentativa
  aparece em **Administração → Trilha** com a origem `PESSOA_COM_CESINHAIA`.
- Enquanto a assistente trabalha, o chat mostra uma única linha com a contagem de etapas e o tempo correndo
  ("Passo a passo · 4 etapas · 2,3 s"). Clique nela para ver o que foi feito por baixo dos panos (contexto,
  chamada ao Ollama, verificação de acesso, ferramenta, cartão) e clique em uma etapa para ver o detalhe
  completo. A chave do Ollama nunca aparece ali.

## Simplificações desta PoC

- **Identidade:** OIDC com o Keycloak. O AudixPress usa SAML; a PoC não testou SAML nem federação com AD/LDAP.
  A criação de usuário é no primeiro login (sem SCIM), então quem é desligado no provedor fica na lista da
  aplicação, sem conseguir entrar.
- **Operador:** reconhecido pelo login (`adm`). Quem puder criar no provedor um usuário com esse login antes do
  operador verdadeiro entrar herda o grupo restrito. No produto, o vínculo deve ser pelo `sub` ou por um
  provedor de identidade separado para o time do fornecedor.
- **Conta de serviço:** a aplicação guarda uma credencial capaz de criar usuários e mudar grupos no realm. No
  produto ela precisa de cofre de segredos e, de preferência, de permissão limitada aos grupos do sistema.
  A criação pela tela só foi testada no Keycloak 26.8.
- **Sessão:** o controle de tokens já sincronizados fica em memória; com mais de uma instância, cada uma
  sincroniza por conta própria (sem prejuízo, só repetição).
- **Escopo:** um único tipo ("só registros próprios"), aplicado às vendas. O desenho prevê sete tipos.
- **Fora da PoC:** horário de acesso, nível de gestão, visibilidade por campo e classes de dado, segregação de
  funções, checagem de saída da assistente, tokens de integração e SCIM.
- **Administrador:** o `adm` acumula o papel de administrador do cliente e o de operador CSR Software e Consultoria para facilitar
  o teste; no produto são pessoas e grupos diferentes.
- **Segurança de produção:** não há proteção dedicada contra CSRF. O segredo do cliente OIDC,
  as senhas de teste e a senha do console do Keycloak estão no repositório, e o Keycloak roda em modo de
  desenvolvimento (`start-dev`, HTTP): tudo isso vale só para a PoC.
