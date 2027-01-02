# FinSight

[![CI](https://github.com/Tributino03/FinSight/actions/workflows/ci.yml/badge.svg)](https://github.com/Tributino03/FinSight/actions/workflows/ci.yml)

API de finanças pessoais em Spring Boot, com PostgreSQL, Redis e autenticação JWT.

## Arquitetura

```mermaid
flowchart LR
    C[Cliente] --> F[Filtros: JWT e rate limit]
    F --> API[Controllers]
    API --> S[Services]
    S --> DB[(PostgreSQL + Flyway)]
    F --> R[(Redis: tokens revogados e limites)]
    S --> R
    S --> M[SMTP / Mailpit]
```

## Pré-requisitos

- JDK 21
- Docker com Docker Compose

## Subindo do zero

1. Crie o `.env` e preencha as senhas e o `JWT_SECRET` (mínimo de 32 bytes, `openssl rand -hex 32`).
   `DB_USERNAME` e `DB_PASSWORD` precisam ser iguais a `POSTGRES_USER` e `POSTGRES_PASSWORD`.

   ```bash
   cp .env.example .env
   ```

2. Suba PostgreSQL, Redis e Mailpit (e-mails em http://localhost:8025):

   ```bash
   docker compose up -d
   ```

3. Exporte as variáveis e inicie com o perfil `dev` (a aplicação não lê o `.env` sozinha):

   ```bash
   set -a; source .env; set +a
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```

## Swagger

Com o perfil `dev`: http://localhost:8080/swagger-ui.html (JSON em `/v3/api-docs`).
Sem ele, a documentação fica desligada e essas rotas respondem 404. **Não use `dev` em produção.**

Roteiro até o primeiro débito:

1. `POST /api/users` (cadastro, responde 202).
2. `POST /api/auth/login` e cole o token em **Authorize**.
3. `POST /api/accounts` e anote o `id`.
4. `GET /api/categories/expense` e escolha uma categoria.
5. `POST /api/transactions/account/{accountId}/category/{categoryId}/debit` com um UUID novo em `Idempotency-Key`.

## Primeiro administrador

O cadastro sempre cria `USER`. Promova o primeiro direto no banco:

```bash
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  -c "UPDATE users SET role = '"'"'ADMIN'"'"' WHERE email = '"'"'maria@example.com'"'"';"'
```

Desativar ou rebaixar um admin pela API exige que restem pelo menos dois admins ativos.

## Testes

```bash
./mvnw clean verify
```

Os testes de integração (`*IT`) usam Testcontainers e precisam do Docker rodando.

## Decisões

### Lock em operações financeiras

Débito, crédito e cancelamento bloqueiam a linha da conta (lock pessimista), para que duas operações
simultâneas não leiam o mesmo saldo. O usuário usa lock otimista (`@Version`) e conflitos viram 409.
Operações administrativas são serializadas por uma linha de lock própria, para que duas chamadas
paralelas não furem o mínimo de administradores.

### Idempotência

Débito e crédito exigem `Idempotency-Key` (16 a 100 caracteres), única por usuário, válida por 24 horas.
A chave é gravada na mesma transação do lançamento: se ele falhar, a chave não fica presa.
Repetir a mesma requisição devolve a resposta original com `Idempotent-Replayed: true`;
usar a chave com outro corpo, conta, categoria ou tipo devolve 422.

### tokenVersion

O JWT (HS256, 2 horas) leva o id do usuário e o `tokenVersion`. Trocar ou redefinir a senha e desativar
o usuário incrementam a versão e invalidam todos os tokens anteriores. O logout revoga só o token atual,
guardando o `jti` no Redis até ele expirar. O papel é lido do banco a cada requisição.

### Redis fora do ar: fail-open ou fail-closed

| Ponto | Comportamento | Motivo |
| --- | --- | --- |
| Consulta de token revogado e logout | fail-closed (503) | não aceitar token possivelmente revogado |
| Limites de cadastro, login, senha | fail-closed (503) | não liberar força bruta |
| Limite geral por usuário | fail-open | não é uma barreira de autenticação |

Na prática, requisições autenticadas já recebem 503 na consulta de revogação; o fail-open do limite geral
só importa se o Redis falhar entre as duas chamadas.

### Histórico financeiro

Contas são arquivadas, não apagadas. Lançamentos são cancelados, não removidos. O saldo por data mostra o
que o sistema exibia naquela data, e um cancelamento posterior não altera datas anteriores.

## Riscos aceitos

- Lançamentos retroativos são aceitos, mesmo que o saldo de uma data passada fique negativo.
- Não há refresh token nem MFA.
- O limite de login por conta permite que um terceiro bloqueie temporariamente o login de outra pessoa.
- O limite por IP usa o endereço da conexão. Atrás de proxy, é preciso configurar `server.forward-headers-strategy`
  (veja `application.properties`).
- `DELETE /api/users/me` apaga em definitivo o usuário, as contas e os lançamentos.
- E-mails não têm reenvio automático: uma falha de SMTP só é registrada em log.
- A configuração de SMTP do repositório (Mailpit) não usa autenticação nem TLS; produção precisa sobrescrevê-la.
