# Kanban-Backend

[![CI](https://github.com/deividbeise-blip/Kanban-Backend/actions/workflows/ci.yml/badge.svg?branch=develop)](https://github.com/deividbeise-blip/Kanban-Backend/actions/workflows/ci.yml)

API REST do **Kanban colaborativo**: cadastro e login com 2FA por e-mail, equipes com um *master*, convites por e-mail, quadro de tarefas (To do → Doing → Revision → Done) e notificações.

Ela atende o front-end Angular do repositório **`Kanban-Frontend`**, publicado na Vercel, em outro domínio. Por isso o CORS é configurável.

## Stack

| Camada          | Tecnologia                                                    |
|-----------------|---------------------------------------------------------------|
| Linguagem       | Java 21                                                       |
| Framework       | Spring Boot 4.1 (Web MVC, Security, Data JPA, Mail, Actuator) |
| E-mail          | API HTTP do Brevo (produção) ou SMTP/Gmail (local)            |
| Banco de dados  | PostgreSQL + Flyway (migrations)                              |
| Autenticação    | JWT (jjwt 0.12), BCrypt                                       |
| Documentação    | springdoc-openapi (Swagger UI)                                |
| Build           | Maven (wrapper `mvnw`)                                        |
| Testes          | JUnit 5 + Testcontainers (PostgreSQL) + Cucumber (BDD)        |
| Deploy          | Docker (multi-stage), Render ou Railway                       |

## Rodando localmente

### 1. Pré-requisitos

- JDK 21
- PostgreSQL 14 ou mais novo, rodando em `localhost:5432`
- (Opcional) Docker, para rodar o teste de contexto e a imagem

O Maven não precisa estar instalado: use `./mvnw` (Linux/macOS) ou `mvnw.cmd` (Windows).

### 2. Banco de dados

Crie um banco vazio (ou use o `postgres` padrão). **Não é preciso criar tabelas**: na primeira subida, o Flyway executa `src/main/resources/db/migration/V1__baseline.sql`.

```sql
CREATE DATABASE kanban;
```

### 3. Variáveis de ambiente

| Variável               | Obrigatória | Padrão                                     | Exemplo (fictício)                                     | Descrição                                                         |
|------------------------|:-----------:|--------------------------------------------|--------------------------------------------------------|-------------------------------------------------------------------|
| `DB_URL`               | não         | `jdbc:postgresql://localhost:5432/postgres` | `jdbc:postgresql://localhost:5432/kanban`              | URL JDBC do PostgreSQL                                            |
| `DB_USERNAME`          | **sim**     | –                                          | `kanban`                                               | Usuário do banco                                                  |
| `DB_PASSWORD`          | **sim**     | –                                          | `<senha-do-banco>`                                     | Senha do banco                                                    |
| `JWT_SECRET`           | **sim**     | –                                          | `<string aleatória com 32+ caracteres>`                | Chave HMAC que assina os JWT (mínimo de 32 bytes)                 |
| `BREVO_API_KEY`        | em produção | –                                          | `<chave-da-api-do-brevo>`                              | Com ela, os e-mails saem pela API HTTP do Brevo. Sem ela, usa SMTP |
| `MAIL_FROM`            | com Brevo   | –                                          | `no-reply@seudominio.com`                              | Remetente verificado no Brevo                                     |
| `MAIL_FROM_NAME`       | não         | `Kanban`                                   | `Kanban`                                               | Nome do remetente (Brevo)                                         |
| `GMAIL_USERNAME`       | só no SMTP  | –                                          | `minha-conta@gmail.com`                                | Conta remetente no modo SMTP (local)                              |
| `GMAIL_APP_PASSWORD`   | só no SMTP  | –                                          | `<senha-de-app-do-google>`                             | Senha de app da conta (não é a senha normal)                      |
| `MAIL_HOST`            | não         | `smtp.gmail.com`                           | `smtp.gmail.com`                                       | Servidor SMTP                                                     |
| `MAIL_PORT`            | não         | `587`                                      | `587`                                                  | Porta SMTP (STARTTLS)                                             |
| `MAIL_TIMEOUT_MS`      | não         | `10000`                                    | `10000`                                                | Timeout de conexão e leitura (Brevo e SMTP)                       |
| `GOOGLE_CLIENT_ID`     | for Google sign-in | –                                   | `<id>.apps.googleusercontent.com`                      | OAuth client ID used by the frontend. Google ID tokens must have it as audience. Without it, `/api/auth/google` rejects every token |
| `FRONTEND_URL`         | não         | `http://localhost:5173`                    | `https://kanban-frontend.vercel.app`                   | Base dos links enviados por e-mail (ex.: redefinição de senha)    |
| `CORS_ALLOWED_ORIGINS` | não         | `http://localhost:5173`                    | `https://kanban-frontend.vercel.app,http://localhost:5173` | Origens liberadas no CORS, separadas por vírgula             |
| `SWAGGER_ENABLED`      | não         | `true`                                     | `false`                                                | Liga/desliga o Swagger UI e o `/v3/api-docs`                      |
| `JPA_SHOW_SQL`         | não         | `false`                                    | `true`                                                 | Mostra o SQL do Hibernate no log                                  |
| `PORT`                 | não         | `8080`                                     | `10000`                                                | Porta HTTP (o Render/Railway define sozinho)                      |

**Modos de envio de e-mail** (2FA e redefinição de senha):

- **`BREVO_API_KEY` definida** → API HTTP do Brevo (`POST https://api.brevo.com/v3/smtp/email`). Funciona onde as portas SMTP são bloqueadas, como no Render gratuito. Exige `MAIL_FROM`.
- **`BREVO_API_KEY` vazia ou ausente** → SMTP via `JavaMailSender` (Gmail por padrão). É o modo do desenvolvimento local.

O log de inicialização mostra qual modo está ativo: `Envio de e-mail configurado via API do Brevo` ou `... via SMTP`.

> Nunca commite valores reais. O `.gitignore` já ignora arquivos `.env`.

### 4. Subindo a aplicação

```bash
./mvnw spring-boot:run          # Linux/macOS
mvnw.cmd spring-boot:run        # Windows
```

- API: `http://localhost:8080`
- Swagger UI: `http://localhost:8080/swagger-ui/index.html`
- Health check: `http://localhost:8080/actuator/health`

### 5. Testes

```bash
./mvnw test
```

O `contextLoads` sobe um PostgreSQL descartável com **Testcontainers**, aplica as migrations e valida o esquema contra as entidades. Ele precisa de Docker; sem Docker, o teste é **pulado** (não falha).

### 6. Rodando com Docker

```bash
docker build -t kanban-backend .
docker run --rm -p 8080:8080 \
  -e DB_URL=jdbc:postgresql://host.docker.internal:5432/kanban \
  -e DB_USERNAME=... -e DB_PASSWORD=... -e JWT_SECRET=... \
  -e BREVO_API_KEY=... -e MAIL_FROM=... \
  kanban-backend
```

## Running locally with Docker

The `docker-compose.yml` at the repository root starts PostgreSQL 18 and the backend together. You don't need JDK, Maven or PostgreSQL installed.

### Prerequisites

- Docker with Docker Compose v2 (Docker Desktop on Windows/macOS, Docker Engine + compose plugin on Linux)
- Free ports `8080` (API) and `5432` (PostgreSQL). If `5432` is taken, set `POSTGRES_HOST_PORT` in `.env`

### 1. Create your `.env`

```bash
cp .env.example .env          # Linux/macOS/Git Bash
copy .env.example .env        # Windows cmd
```

Edit `.env` and at least set `DB_PASSWORD` and `JWT_SECRET` (32+ bytes, e.g. `openssl rand -base64 48`). `.env` is git-ignored. Never commit real secrets.

Inside Compose, `DB_URL` always points at the `postgres` service, so the `DB_URL` value in `.env` is only used when you run the app outside Docker.

> Variables already set in your shell (e.g. `DB_PASSWORD`) take precedence over `.env` for `DB_USERNAME`, `DB_PASSWORD`, `POSTGRES_DB` and `POSTGRES_HOST_PORT`. Postgres and the backend always receive the same values, but the database volume keeps the password it was created with. If you change it, reset the volume (see below).

### 2. Start

```bash
docker compose up --build
```

The backend waits for PostgreSQL to be healthy (`pg_isready`), then Flyway applies the migrations. When it's up:

- API: `http://localhost:8080`
- Ping: `http://localhost:8080/ping` → `pong`
- Swagger UI: `http://localhost:8080/swagger-ui/index.html`

Add `-d` to run in the background and `docker compose logs -f backend` to follow the logs.

### 3. Stop

```bash
docker compose down
```

The data stays in the `postgres-data` named volume and is still there next time you start.

### 4. Reset the database

```bash
docker compose down -v
```

`-v` removes the `postgres-data` volume. The next `docker compose up` creates an empty database and Flyway runs all migrations again.

### Full stack (frontend + backend + database)

The `frontend` service builds the Angular app from the frontend repository and serves it with nginx, which proxies `/api/` and `/ws` to the backend. It belongs to the `fullstack` compose profile, so plain `docker compose up` still starts only PostgreSQL and the backend.

**Folder layout.** Clone both repositories side by side, in the same parent folder. The frontend folder must be named exactly `Kanban-Frontend`, because the build context is `../Kanban-Frontend`:

```
<parent folder>/
├── kanbanbackend/      # this repository (any folder name)
└── Kanban-Frontend/    # frontend repository (this exact name)
```

```bash
git clone https://github.com/deividbeise-blip/Kanban-Frontend.git Kanban-Frontend
```

The image is built from whatever branch is checked out in `Kanban-Frontend`.

**Start everything** (from this repository, with `.env` created as in step 1):

```bash
docker compose --profile fullstack up --build
```

- App: `http://localhost:4200`
- API (direct): `http://localhost:8080`

The browser only talks to `http://localhost:4200`; nginx forwards `/api/...` and the `/ws` WebSocket to `http://backend:8080` inside the compose network, so there is no CORS. nginx resolves the backend on each request, so the frontend comes up right away and `/api` calls return `502` until the backend has started.

**Configuration** (in `.env`):

| Variable             | Default | Description |
|----------------------|---------|-------------|
| `FRONTEND_HOST_PORT` | `4200`  | Host port of the frontend. If you change it, set `FRONTEND_URL` and `CORS_ALLOWED_ORIGINS` to the new `http://localhost:<port>` |
| `GOOGLE_CLIENT_ID`   | empty   | Used by the backend and baked into the frontend bundle at build time. Empty hides the Google button. After changing it, rebuild with `--build` |

**Stop:** `docker compose --profile fullstack down`. Pass the profile here too, so the frontend container is included.

### Tests

With Docker running, `./mvnw test` also runs the integration tests (`SpringBootKanbanApplicationTests`, `TeamManagementIntegrationTest`). They start a throwaway `postgres:18-alpine` with Testcontainers and don't need the Compose stack. Without Docker they are skipped.

### Functional tests (Cucumber)

The functional suite describes the main user flows in plain English, one file per area, in [`src/test/resources/features/`](src/test/resources/features/): registration and login with the email code, password reset, Google sign-in, teams and invitations, tasks, membership rules, chat, the real-time board and the MCP endpoint used by AI assistants.

Each scenario runs against the real application, started on a random port with a throwaway PostgreSQL (Testcontainers). The steps use the HTTP API, plus a STOMP client for the chat and the board. Every scenario starts from an empty database. Nothing leaves the machine: emails are captured in memory, so the steps can read the 2FA code and the reset link, and the Google token check is mocked.

Run it with Docker running:

```bash
./mvnw verify                                    # whole build, functional suite included
./mvnw test -Dtest=CucumberIntegrationTest       # functional suite only
```

Unlike the JUnit integration tests, this suite **fails** without Docker instead of being skipped.

Reports:

- HTML: `target/cucumber-reports/cucumber.html` (open it in a browser)
- JSON: `target/cucumber-reports/cucumber.json`
- JUnit XML: `target/surefire-reports/TEST-br.com.devbeise.spring_boot_kanban.functional.CucumberIntegrationTest.xml`

On GitHub Actions, the HTML report is attached to every run as the `cucumber-report` artifact.

To add a scenario, write it in the matching `.feature` file and reuse the existing steps in [`src/test/java/.../functional/steps/`](src/test/java/br/com/devbeise/spring_boot_kanban/functional/steps/). Add a step only when no existing one fits.

## Using Kanban with an AI assistant

The backend is also an [MCP](https://modelcontextprotocol.io) server, so an AI assistant such as Claude can work on your boards for you: "create a task to review the PR on the Apollo board and assign it to Bob", "move the login bug to Revision", "what is still in To do?".

The assistant acts **as you**, with the same permissions and rules as the web app. Tasks it creates or moves show up live on the boards other members have open.

### 1. Create a personal access token

The MCP endpoint does not accept your login token. It only accepts a **personal access token** (`kbn_...`), which you create while logged in:

```bash
curl -X POST https://kanban-backend-m8xf.onrender.com/api/tokens \
  -H "Authorization: Bearer <your login access token>" \
  -H "Content-Type: application/json" \
  -d '{"name": "Claude Code on my laptop"}'
```

The response has a `token` field. **Copy it now: it is shown only once.** The server keeps only its SHA-256 hash.

| Method | Route                     | Description                                                                 |
|--------|---------------------------|-----------------------------------------------------------------------------|
| POST   | `/api/tokens`             | Creates a token (`{"name": "..."}`). Returns the raw token once. 409 if you already have 5 active tokens |
| GET    | `/api/tokens`             | Your active tokens: id, name, prefix (`kbn_Ab12Cd34`), createdAt, lastUsedAt. Never the token itself |
| DELETE | `/api/tokens/{tokenId}`   | Revokes a token. It stops working on the MCP endpoint right away            |

These routes need your normal login token. A personal access token only works on `/mcp`: it is rejected by the REST API and the WebSocket, and your login token is rejected by `/mcp`.

### 2. Connect the assistant

Replace `kbn_YOUR_TOKEN` with your token.

**Claude Code:**

```bash
claude mcp add --transport http kanban https://kanban-backend-m8xf.onrender.com/mcp \
  --header "Authorization: Bearer kbn_YOUR_TOKEN"
```

Run `/mcp` inside Claude Code to check that `kanban` is connected.

**Claude Desktop:** add the server to `claude_desktop_config.json` (Settings → Developer → Edit Config). Claude Desktop reaches remote servers with custom headers through the [`mcp-remote`](https://www.npmjs.com/package/mcp-remote) bridge, which needs Node.js:

```json
{
  "mcpServers": {
    "kanban": {
      "command": "npx",
      "args": [
        "-y",
        "mcp-remote",
        "https://kanban-backend-m8xf.onrender.com/mcp",
        "--header",
        "Authorization:${KANBAN_AUTH}"
      ],
      "env": {
        "KANBAN_AUTH": "Bearer kbn_YOUR_TOKEN"
      }
    }
  }
}
```

The header value is passed through `env` because spaces inside `args` break on some systems. Restart Claude Desktop after saving.

On the free Render plan the server sleeps when idle, so the first call after a while can take up to a minute.

### 3. Tools

| Tool            | What it does                                                                                          |
|-----------------|-------------------------------------------------------------------------------------------------------|
| `list_teams`    | Lists your teams (id, name, master). The starting point to find team ids                              |
| `get_board`     | Board of a team: columns `To do`, `Doing`, `Revision`, `Done`, each with its tasks                    |
| `list_members`  | Members of a team (user id, name, email, master). Used to find who can be assigned                    |
| `create_team`   | Creates a team; you become its master                                                                 |
| `invite_member` | Invites someone by the email of their Kanban account (master only). They accept in the app            |
| `create_task`   | Creates a task: title, optional description, column (default `To do`) and assignee (default you)      |
| `update_task`   | Changes the title and/or description of a task                                                       |
| `move_task`     | Moves a task to another column. Only the master can move a task to `Done`                             |
| `assign_task`   | Sets the assignee of a task (must be a team member)                                                   |
| `unassign_task` | Leaves a task without an assignee                                                                     |
| `delete_task`   | Deletes a task. Refused unless called with `confirm=true`, after you confirm                         |

On purpose, the assistant **cannot** delete a team, remove a member, leave a team or transfer the master role: do those in the app.

### How it works

- Endpoint: `POST /mcp`, [Streamable HTTP](https://modelcontextprotocol.io/specification/2025-06-18/basic/transports#streamable-http) transport in **stateless** mode (Spring AI MCP server): each request stands alone and no session is kept in memory.
- Every tool calls the same services as the REST API, so permissions, business rules, notifications and real-time board events are the same.
- Errors come back as plain messages the assistant can relay, e.g. `You are not a member of this team.`
- Rate limit: 60 MCP requests per minute per token (`MCP_RATE_LIMIT_PER_MINUTE`), kept in memory. Above it the endpoint answers `429` with `Retry-After`.
- `lastUsedAt` is written at most once every 5 minutes per token, not on every call.
- Every tool call is logged (logger `kanban.mcp.audit`) with user id, token id, tool name and success/error. The token and the task content are never logged.

## Endpoints

Todas as rotas, exceto as marcadas como **públicas**, exigem `Authorization: Bearer <accessToken>`.

### Autenticação — `/api/auth`

| Método | Rota               | Acesso  | Descrição                                                                 |
|--------|--------------------|---------|---------------------------------------------------------------------------|
| POST   | `/login`           | pública | E-mail e senha. Devolve os tokens ou `requiresTwoFactor: true`            |
| POST   | `/google`          | pública | Sign in with Google. Body: `{"idToken": "..."}`. Returns the tokens directly (no 2FA) |
| POST   | `/verify-2fa`      | pública | Confere o código de 6 dígitos enviado por e-mail e devolve os tokens      |
| POST   | `/resend-2fa`      | pública | Reenvia o código 2FA (respeita o cooldown)                                |
| POST   | `/forgot-password` | pública | Envia o link de redefinição de senha (resposta sempre genérica)           |
| POST   | `/reset-password`  | pública | Troca a senha usando o token do link                                      |
| POST   | `/refresh`         | pública | Troca um refresh token válido por um novo par de tokens                   |

### Usuários — `/api/users`

| Método | Rota        | Acesso  | Descrição                  |
|--------|-------------|---------|----------------------------|
| POST   | `/register` | pública | Cadastro de usuário        |
| GET    | `/me`       | autenticada | Dados do usuário logado |

### Equipes — `/api/teams` e `/api/team-members`

| Método | Rota                             | Descrição                                               |
|--------|----------------------------------|---------------------------------------------------------|
| POST   | `/api/teams`                     | Cria equipe; quem cria vira *master* e membro           |
| GET    | `/api/teams/mine`                | Equipes de que o usuário participa                      |
| GET    | `/api/team-members/team/{teamId}` | Membros da equipe (só para membros)                    |
| PUT    | `/api/teams/{teamId}`            | Renomeia a equipe (só o master). Corpo: `{"name": "..."}` |
| DELETE | `/api/teams/{teamId}`            | Exclui a equipe e tudo dela (só o master) → `204`       |
| POST   | `/api/teams/{teamId}/transfer-master` | Passa o papel de master a outro membro. Corpo: `{"userId": 5}` |
| DELETE | `/api/teams/{teamId}/members/{userId}` | Remove um membro (só o master) → `204`           |
| POST   | `/api/teams/{teamId}/leave`      | Sai da equipe (qualquer membro, menos o master) → `204` |

### Convites

| Método | Rota                                       | Descrição                                      |
|--------|--------------------------------------------|------------------------------------------------|
| POST   | `/api/teams/{teamId}/invitations`          | Master convida um usuário pelo e-mail          |
| GET    | `/api/teams/{teamId}/invitations`          | Master vê os convites pendentes da equipe      |
| GET    | `/api/invitations/mine`                    | Convites pendentes recebidos                   |
| POST   | `/api/invitations/{invitationId}/accept`   | Aceita: o usuário vira membro da equipe        |
| POST   | `/api/invitations/{invitationId}/decline`  | Recusa o convite                               |
| DELETE | `/api/teams/{teamId}/invitations/{invitationId}` | Master cancela um convite pendente (status vira `CANCELED`) → `204` |

### Tasks — `/api/tasks`

| Método | Rota                  | Descrição                                                     |
|--------|-----------------------|---------------------------------------------------------------|
| POST   | `/`                   | Cria task (qualquer membro; só o master cria já em `Done`)    |
| PUT    | `/{taskId}`           | Edita título, descrição e responsável (qualquer membro; não muda status) |
| PATCH  | `/{taskId}/status?status=` | Move a task entre `To do`, `Doing`, `Revision` e `Done`  |
| DELETE | `/{taskId}`           | Exclui a task (qualquer membro); notificações antigas são mantidas |
| GET    | `/team/{teamId}?status=` | Lista as tasks da equipe, com filtro opcional por status   |

### Notificações — `/api/notifications`

| Método | Rota          | Descrição                              |
|--------|---------------|----------------------------------------|
| GET    | `/`           | Notificações do usuário logado         |
| PATCH  | `/{id}/read`  | Marca uma notificação como lida        |

### Team chat (WebSocket + STOMP)

Real-time text chat per team. Only team members can read or send messages. Text only: no editing, deleting or attachments.

**Endpoint:** `ws://<host>/ws` (`wss://` in production). It's native WebSocket with no SockJS fallback, speaking STOMP 1.2 over the in-memory simple broker. Allowed origins come from `CORS_ALLOWED_ORIGINS`, the same setting the REST API uses.

**Authentication:** send the access token on the STOMP `CONNECT` frame (browsers can't set headers on the WebSocket handshake itself):

```
CONNECT
Authorization:Bearer <accessToken>
```

A missing, invalid or expired token, or a refresh token, gets a STOMP `ERROR` frame (`message: Token de acesso ausente ou inválido.`) and the connection is closed. After the access token expires, an open connection stays open. Reconnect with a fresh token when you refresh it.

**Destinations:**

| Frame       | Destination                     | Who     | Description |
|-------------|---------------------------------|---------|-------------|
| `SUBSCRIBE` | `/topic/teams/{teamId}/chat`    | members | Receives every new message of the team |
| `SEND`      | `/app/teams/{teamId}/chat`      | members | Sends a message. Body (JSON): `{"content": "..."}` |
| `SUBSCRIBE` | `/user/queue/errors`            | any authenticated user | Validation errors for messages you sent, e.g. `{"message": "A mensagem não pode estar vazia."}` |

Messages broadcast on `/topic/teams/{teamId}/chat`:

```json
{ "id": 42, "teamId": 7, "senderId": 3, "senderName": "Ana", "content": "Hi team", "createdAt": "2026-12-07T04:12:30.123456Z" }
```

- `content` is trimmed and must be 1 to 2000 characters. Invalid content is reported on `/user/queue/errors` and the connection stays open.
- A non-member subscribing or sending, or any other destination (including `SEND` straight to `/topic/...`), gets an `ERROR` frame and the connection is closed.

**History (REST):**

| Method | Route | Description |
|--------|-------|-------------|
| GET | `/api/teams/{teamId}/messages?before={messageId}&size={n}` | Members only (`403` otherwise). Without `before`, returns the latest messages. With `before`, returns messages older than that message. `size` defaults to `50`, max `100`. `404` if `before` is not a message of this team |

```json
{ "messages": [ /* oldest -> newest */ ], "nextCursor": 13, "hasMore": true }
```

To load older messages, call again with `before=nextCursor` until `hasMore` is `false`.

Messages are stored in `chat_messages` (migration `V3`). Deleting a team deletes its messages (`ON DELETE CASCADE`). The chat holds no database connection per WebSocket session and uses no polling or scheduled jobs. Connections are borrowed only for short queries: `CONNECT` loads the user once, `SUBSCRIBE` checks membership, and `SEND` checks membership (in the STOMP interceptor and again in the service) and inserts the message.

### Real-time board (WebSocket + STOMP)

Every member with the board open receives task changes as they happen. It uses the same `/ws` endpoint, the same `CONNECT` authentication and the same membership check as the team chat.

| Frame       | Destination                   | Who     | Description |
|-------------|-------------------------------|---------|-------------|
| `SUBSCRIBE` | `/topic/teams/{teamId}/board` | members | Receives every task change of the team |

The topic is receive-only. Changes still go through the REST endpoints (`/api/tasks`, `/api/team-members`, `/api/teams`), and a `SEND` to the board gets an `ERROR` frame (`Destino não permitido.`). A non-member who subscribes gets an `ERROR` frame and the connection is closed, as in the chat.

**Event format:**

```json
{
  "type": "TASK_MOVED",
  "teamId": 7,
  "taskId": 42,
  "task": { "id": 42, "title": "Login page", "description": "...", "status": "Doing", "userId": 3, "userName": "Ana", "teamId": 7 },
  "actorId": 3,
  "timestamp": "2026-12-07T04:12:30.123456Z"
}
```

| `type` | Sent when | `task` |
|--------|-----------|--------|
| `TASK_CREATED` | `POST /api/tasks` | The new task |
| `TASK_UPDATED` | `PUT /api/tasks/{taskId}` (title, description, assignee). Also sent once per task when a member leaves or is removed and their tasks become unassigned | The task after the change (`userId`/`userName` are `null` when unassigned) |
| `TASK_MOVED` | `PATCH /api/tasks/{taskId}/status` (column change) | The task after the change |
| `TASK_DELETED` | `DELETE /api/tasks/{taskId}` | `null`: use `taskId` |
| `TEAM_DELETED` | `DELETE /api/teams/{teamId}` | `null` (`taskId` is also `null`). The board should close |

- `task` has the same format the REST API returns (`TaskDto`).
- `actorId` is the user who made the change. Clients can skip events they caused themselves, because they already have the REST response.
- Events are sent only **after the database transaction commits**, through `@TransactionalEventListener(phase = AFTER_COMMIT)`. A change that fails or is rolled back sends nothing.
- No extra queries are made to build events: they use the task already loaded or saved. When a member leaves, the existing unassign `UPDATE` uses PostgreSQL `RETURNING`, so the changed rows come back in the same round trip.
- The in-memory broker keeps no history. After a reconnect, reload the board with `GET /api/tasks/team/{teamId}`.

### Health check

| Método | Rota               | Acesso  | Descrição                                          |
|--------|--------------------|---------|----------------------------------------------------|
| GET    | `/actuator/health` | pública | `{"status":"UP"}` quando a aplicação e o banco estão ok |

## Regras de negócio

- **RN01** – Qualquer **membro** da equipe cria, edita e exclui tasks. O responsável pode ser qualquer membro da equipe.
- **RN02** – Só o *master* pode pôr uma task em **Done**, seja pelo `PATCH /status`, seja criando a task já com esse status. Os demais membros movem entre `To do`, `Doing` e `Revision`. A edição (`PUT`) não altera o status.
- **RN10** – Quando alguém recebe uma task (na criação ou quando a edição troca o responsável), recebe uma notificação. A exceção é quando quem fez a ação é o próprio responsável.
- **2FA condicional** – O código por e-mail só é pedido no primeiro login ou quando o último login foi há mais de **3 dias**. Nos outros casos, o login devolve os tokens direto.
- Só membros veem e mexem nas tasks e nos membros de uma equipe; quem não é membro recebe `403`. A gestão da equipe (renomear, convidar, remover membros, transferir master, excluir) é exclusiva do master.

### Gerenciamento de equipe

| Ação | Quem pode | Regras | Erros |
|---|---|---|---|
| **Renomear** | master | Mesmas validações da criação (nome obrigatório, até 100 caracteres) | `403` não é master · `400` nome inválido |
| **Remover membro** | master | Não pode remover a si mesmo. As tasks do removido na equipe ficam **sem responsável**. O removido recebe uma notificação | `403` · `404` não é membro · `409` remover a si mesmo |
| **Sair da equipe** | qualquer membro | O master não pode sair enquanto for master. As tasks de quem sai ficam **sem responsável** | `403` não é membro · `409` "Transfira o papel de master antes de sair da equipe." |
| **Transferir master** | master | O novo master precisa ser outro membro da equipe. O antigo continua como membro comum. O novo master recebe uma notificação | `403` · `400` não é membro · `409` transferir para si mesmo |
| **Excluir equipe** | master | Apaga tudo numa única transação: notificações das tasks da equipe, tasks, convites, membros e a equipe. Os outros membros recebem uma notificação (sem task) avisando da exclusão | `403` |
| **Cancelar convite** | master | Só convites `PENDING`. O status vira `CANCELED` (a linha não é apagada), e a pessoa pode ser convidada de novo. Um convite cancelado não pode mais ser aceito | `403` · `404` convite de outra equipe · `409` convite já respondido |

**Tasks sem responsável:** depois de uma saída ou remoção, a task continua no quadro com `userId` e `userName` nulos. Ela pode ser listada e mudar de status normalmente. Para atribuir de novo, o master usa `PUT /api/tasks/{taskId}`, que continua exigindo um responsável membro da equipe.

## Decisões técnicas

- **JWT stateless com access e refresh token.** O access token dura 1 hora e o refresh token, 3 dias. Nada fica guardado no servidor: o `/refresh` valida a assinatura e a validade e emite um par novo. Por isso não existe mais a tabela `refresh_tokens`.
- **2FA com limite de tentativas e cooldown.** O código de 6 dígitos vale 15 minutos e aceita até **5 tentativas**. Depois disso, é invalidado. O reenvio só é permitido **60 segundos** depois do último envio.
- **Tokens de verificação guardados como hash SHA-256.** O banco nunca guarda o código 2FA nem o token de redefinição de senha em texto puro; só o hash (64 caracteres hex). O link de redefinição vale 30 minutos.
- **Sign in with Google.** The frontend gets an ID token from Google Identity Services and sends it to `POST /api/auth/google`. The backend verifies it with Spring Security's `NimbusJwtDecoder` against Google's public keys (`https://www.googleapis.com/oauth2/v3/certs`), checking the signature, the issuer (`accounts.google.com` or `https://accounts.google.com`), the audience (`GOOGLE_CLIENT_ID`), the expiration and `email_verified = true`. Any failure returns `401`.
  - If the email already exists, that user is signed in. Otherwise a user is created with Google's name and email and **no password**.
  - There is no email 2FA step: Google already authenticated the user.
  - A user without a password cannot use `/login` (it returns `401` with a message pointing to Google sign-in). They can set a password through `forgot-password`/`reset-password`.
- **Mensagem genérica no login.** E-mail inexistente e senha errada devolvem a mesma mensagem ("Email ou senha incorretos."), para não revelar quais e-mails estão cadastrados. O `forgot-password` segue a mesma ideia.
- **Convites por e-mail com aceite.** O master convida pelo e-mail de um usuário já cadastrado. O convite fica `PENDING` até ser aceito ou recusado, e o master é notificado nos dois casos. Um índice único parcial (`uq_team_invitations_pending`) impede dois convites pendentes para a mesma pessoa na mesma equipe.
- **Flyway + `ddl-auto: validate`.** O esquema é versionado em `src/main/resources/db/migration`. O Hibernate não cria nem altera tabelas, só confere se o banco bate com as entidades. Um banco antigo, que já tinha as tabelas, recebe a V1 como *baseline* (`baseline-on-migrate`). Um banco novo executa a V1 e fica com tudo pronto.
  - **Migrations já aplicadas não podem ser editadas.** Qualquer mudança de esquema vira um arquivo novo: `V2__descricao.sql`, `V3__...`.
- **E-mail por API HTTP em produção.** O Render gratuito bloqueia as portas SMTP, então os e-mails saem pela API transacional do Brevo, via HTTPS, usando o `RestClient` do Spring (sem SDK). Sem a chave, o envio cai no SMTP local. Nos dois modos, uma falha vira `MailException`: o login com 2FA responde erro, e o `forgot-password` só registra a falha no log (a resposta continua genérica).
- **Pronto para nuvem.** A porta vem de `PORT`, os headers `X-Forwarded-*` do proxy são respeitados, o CORS aceita várias origens e só o `/actuator/health` do Actuator fica exposto, sem detalhes.

## Deploy (Render)

O deploy usa o `Dockerfile` da raiz: build multi-stage com JDK 21, execução com JRE 21 Alpine, usuário não-root e heap limitado a 75% da memória do container.

### 1. Criar o PostgreSQL

1. No painel do Render: **New → Postgres**.
2. Escolha nome, região (anote: o Web Service deve ficar na **mesma região**) e plano.
3. Depois de criado, abra a página do banco e anote em **Connections**: *Hostname*, *Port*, *Database*, *Username* e *Password*.

### 2. Montar o `DB_URL`

O Render mostra uma URL no formato `postgresql://usuario:senha@host:porta/banco`, mas o Spring precisa do formato JDBC, **sem usuário e senha na URL**:

```
jdbc:postgresql://<Hostname>:<Port>/<Database>
```

- Use o **Internal Hostname** (ex.: `dpg-xxxxxxxx-a`) quando o Web Service estiver na mesma região. É mais rápido e não sai para a internet.
- Se usar o host externo (ex.: `dpg-xxxxxxxx-a.oregon-postgres.render.com`), acrescente `?sslmode=require`.
- Se a porta não aparecer, ela é `5432`.

Usuário e senha vão em `DB_USERNAME` e `DB_PASSWORD`.

### 3. Configurar o Brevo (envio de e-mail)

1. Crie uma conta gratuita em [brevo.com](https://www.brevo.com). O plano gratuito tem um limite diário de envios, suficiente para 2FA e redefinição de senha.
2. **Verifique o remetente.** No menu da conta, vá em **Senders, Domains & Dedicated IPs → Senders → Add a sender**. Informe nome e e-mail e confirme pelo código que o Brevo manda para esse endereço. Esse e-mail será o `MAIL_FROM`.
   - Um remetente `@gmail.com` funciona, mas pode cair no spam ou ser recusado por políticas DMARC. Com um domínio próprio, autentique-o em **Domains** (registros DKIM/DMARC no DNS) para melhorar a entrega.
3. **Gere a chave da API.** Vá em **SMTP & API → API Keys → Generate a new API key**, dê um nome (ex.: `kanban-render`) e copie a chave. Ela só aparece uma vez. Ela será a `BREVO_API_KEY`.
   - Use uma chave de **API** (começa com `xkeysib-`), não a "SMTP key".
4. Se o Brevo responder `401` com mensagem sobre IP não autorizado, desative a restrição em **Security → Authorised IPs**. O Render não tem IP de saída fixo no plano gratuito.
5. Contas novas às vezes ficam em análise antes de liberar o envio transacional. Se os e-mails não saírem, confira os avisos no painel do Brevo.

### 4. Criar o Web Service

1. **New → Web Service** → conecte o repositório `Kanban-Backend`.
2. **Language/Runtime:** `Docker` (o Render detecta o `Dockerfile` na raiz).
3. **Branch:** a branch que será publicada (ex.: `main`).
4. **Region:** a mesma do banco.
5. **Health Check Path:** `/actuator/health`.
6. Configure as variáveis de ambiente abaixo e clique em **Create Web Service**.

| Variável               | Valor                                                                 |
|------------------------|-----------------------------------------------------------------------|
| `DB_URL`               | `jdbc:postgresql://<Hostname>:<Port>/<Database>`                      |
| `DB_USERNAME`          | *Username* do banco no Render                                         |
| `DB_PASSWORD`          | *Password* do banco no Render                                         |
| `JWT_SECRET`           | segredo novo e forte (veja abaixo)                                    |
| `BREVO_API_KEY`        | chave da API do Brevo (`xkeysib-...`)                                 |
| `MAIL_FROM`            | remetente verificado no Brevo                                         |
| `MAIL_FROM_NAME`       | `Kanban` (opcional; esse já é o padrão)                               |
| `FRONTEND_URL`         | URL do front na Vercel, ex.: `https://kanban-frontend.vercel.app`     |
| `CORS_ALLOWED_ORIGINS` | `https://kanban-frontend.vercel.app` (adicione `,http://localhost:5173` se quiser testar o front local contra a API publicada) |
| `SWAGGER_ENABLED`      | `false` em produção (ou `true` enquanto estiver testando)             |
| `GOOGLE_CLIENT_ID`     | OAuth client ID from Google Cloud Console (same one the frontend uses) |

O `PORT` é definido pelo próprio Render. Não é preciso configurá-lo. `GMAIL_USERNAME` e `GMAIL_APP_PASSWORD` **não são necessários** no Render.

### 5. Gerar o `JWT_SECRET`

Gere um valor novo (não reutilize o local), com pelo menos 32 bytes aleatórios:

```bash
openssl rand -base64 48
```

No PowerShell, sem OpenSSL:

```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

Trocar o `JWT_SECRET` invalida todos os tokens emitidos (todos precisam logar de novo).

### 6. Conferir

- No log do deploy devem aparecer `Successfully applied 1 migration ... now at version v1` (só no primeiro deploy) e `Started SpringBootKanbanApplication`.
- `https://<seu-servico>.onrender.com/actuator/health` deve devolver `{"status":"UP"}`.
- O log deve mostrar `Envio de e-mail configurado via API do Brevo`.
- Faça um cadastro e um login de teste **logo no início**, para confirmar que o e-mail do 2FA chega. Se não chegar, procure `Brevo recusou o envio de e-mail: status=... resposta=...` no log: a resposta do Brevo diz o motivo (chave inválida, remetente não verificado, IP não autorizado etc.). O envio também aparece em **Transactional → Logs** no painel do Brevo.

### Observações do plano gratuito

- O serviço "dorme" depois de um tempo sem acesso. A primeira requisição seguinte pode levar de 30 a 60 segundos.
- O PostgreSQL gratuito do Render expira depois de um período. Confira a data no painel e faça backup antes.
- As portas SMTP são bloqueadas no plano gratuito. Por isso, em produção, o envio usa a API HTTP do Brevo (veja o passo 3).
