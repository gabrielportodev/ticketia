# TicketIA

## Sobre

O TicketIA registra mensagens de clientes, confirma o recebimento com um protocolo e usa IA para encaminhar os chamados por setor ou sinalizá-los para revisão. Na área do atendente, a equipe pode corrigir o encaminhamento e consultar o histórico.

<a id="contrato-de-triagem-v1"></a>

O worker consome o evento `ticket.received.v1` do RabbitMQ e valida categoria, prioridade, assunto e indicação de revisão. [Schema de classificação](contracts/classification-v1.schema.json)

Se a IA falhar, a outbox agenda até três retentativas após 1, 2 e 4 segundos. Ao esgotá-las, o evento vai para `ticket.received.v1.dlq`. Na área do atendente, a equipe de revisão pode filtrar por **Falha na triagem**, abrir o chamado e encaminhá-lo manualmente ou solicitar o reprocessamento após a publicação na DLQ. A nova rodada reutiliza o evento original e preserva encaminhamentos manuais.

A fila mostra os recebidos no dia em horário de São Paulo, os chamados encaminhados pela triagem automática, os que estão em revisão e a distribuição por setor. Os indicadores respeitam o acesso da conta e o filtro de setor. A distribuição também mostra os chamados sem setor quando o revisor consulta a fila geral.

## Stack

- **Backend** — Java 21, Spring Boot, PostgreSQL 16+ e Flyway.
- **Frontend** — Node.js 24, Next.js, React, TypeScript, Tailwind CSS e shadcn/ui.
- **Triagem** — RabbitMQ, Spring AI e Groq.

## Configuração

Na raiz do projeto, copie o arquivo de exemplo e preencha `TICKETIA_AI_API_KEY` com sua chave da Groq para rodar a triagem.

```sh
cp .env.example .env
```

Para acessar a área do atendente em `/staff`, configure `TICKETIA_STAFF_USERS` no `.env`. Substitua a senha deste exemplo de conta de revisão.

```dotenv
TICKETIA_STAFF_USERS=[{"username":"revisao","password":"troque-esta-senha","reviewer":true}]
```

## Docker

Com Docker Compose v2 instalado, execute o comando na raiz do projeto.

```sh
docker compose up --build -d
```

Abra [localhost:3000](http://localhost:3000). Para parar o ambiente, rode `docker compose down` na raiz.

## Sem Docker

Inicie PostgreSQL e RabbitMQ com os dados do `.env`. A partir da raiz, inicie a API e o worker pelo ponto de entrada `BackendApplication`. A API roda na porta 8080.

```sh
cd backend
sh mvnw spring-boot:run -Dspring-boot.run.profiles=publisher,worker
```

Em outro terminal, a partir da raiz, inicie o frontend e abra [localhost:3000](http://localhost:3000).

```sh
cd frontend
npm ci
npm run dev
```

## Testes

No diretório `backend/`, com PostgreSQL e Docker em execução, rode `sh mvnw test -Dticketia.test.messaging=true`. O Testcontainers inicia um RabbitMQ isolado para testar a recuperação do broker e o reprocessamento após HTTP 503 de um provedor simulado. Para rodar a suíte sem a integração de mensageria, use `sh mvnw test`. Para gerar o JAR, use `sh mvnw package`.

No diretório `frontend/`, rode `npm run format:check`, `npm run lint` e `npm test`. O último comando inclui o build, que também pode ser executado com `npm run build`.

Para rodar os testes no navegador, no diretório `frontend/`, instale o Chromium com `npx playwright install chromium`. Após `npm test` ou `npm run build`, rode `npm run test:browser`. O Playwright inicia o Next.js e o teste usa uma API local simulada para exercitar a interface autenticada.

O frontend usa Prettier com dois espaços e ESLint. O Node.js descobre `tests/*.test.mjs` e o Playwright busca arquivos `*.spec.ts` em `tests/browser/`. Os testes Java usam JUnit, ficam em `backend/src/test/java` e seguem o padrão `*Tests.java`. Use nomes descritivos em inglês nos dois componentes.
