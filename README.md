# TicketIA

## Sobre

O TicketIA registra mensagens de clientes, confirma o recebimento com um protocolo e usa IA para encaminhar os chamados por setor ou sinalizá-los para revisão. Na área do atendente, a equipe pode corrigir o encaminhamento e consultar o histórico.

<a id="contrato-de-triagem-v1"></a>

O worker consome o evento `ticket.received.v1` do RabbitMQ e valida categoria, prioridade, assunto e indicação de revisão. [Schema de classificação](contracts/classification-v1.schema.json)

Se a IA falhar, a outbox agenda até três retentativas após 1, 2 e 4 segundos. Ao esgotá-las, o evento vai para `ticket.received.v1.dlq`. Na área do atendente, a equipe de revisão pode filtrar por **Falha na triagem**, abrir o chamado e encaminhá-lo manualmente ou solicitar o reprocessamento após a publicação na DLQ. A nova rodada reutiliza o evento original e preserva encaminhamentos manuais.

A fila mostra os recebidos no dia em horário de São Paulo, os chamados encaminhados pela triagem automática, os que estão em revisão e a distribuição por setor. Os indicadores respeitam o acesso da conta e o filtro de setor. A distribuição também mostra os chamados sem setor quando o revisor consulta a fila geral.

## Resposta pelo portal

O comprovante de um novo atendimento exibe o protocolo e uma chave de consulta. O cliente guarda os dois dados e os informa em `/track` para verificar se já há resposta. A chave aparece apenas no comprovante: o backend guarda seu hash e a consulta recebe os dados no corpo da requisição, não no endereço da página.

No detalhe do atendimento, um atendente autorizado pode escrever, revisar e enviar uma resposta. O envio publica o texto no portal e registra o usuário e o horário. Cada atendimento aceita uma resposta, sem edição após o envio, e é encerrado quando ela é enviada. A equipe também pode encerrar um atendimento sem resposta. Um atendimento encerrado não pode ser reaberto nem encaminhado, e a consulta informa o encerramento ao cliente. Chamados anteriores à introdução da chave continuam acessíveis à equipe, mas não recebem respostas pelo portal.

## Limites de uso

A mensagem do cliente tem até 4.000 caracteres. Cada IP pode abrir 10 atendimentos e fazer 30 consultas por minuto. No login do atendente, 5 tentativas sem sucesso bloqueiam o usuário naquele IP até o fim de uma janela de 15 minutos. Acima do limite, a API responde com HTTP 429 e o cabeçalho `Retry-After`. Os valores ficam em `ticketia.limits.*`, no [application.properties](application.properties).

A contagem fica na memória de cada instância da API. Em produção, publique o frontend atrás de um proxy que acrescente o IP do cliente ao `X-Forwarded-For`. Sem ele, o cliente pode forjar esse cabeçalho e contornar os limites por IP.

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

## Avaliação da classificação

O conjunto contém 200 mensagens fictícias em português rotuladas pela intenção principal do cliente. Há 8 mensagens por setor no [conjunto de desenvolvimento](backend/src/test/resources/evaluation/development.tsv), reservado para ajustes de prompt ou da regra, e 32 por setor no [conjunto de avaliação](backend/src/test/resources/evaluation/holdout.tsv), usado para o resultado final.

A comparação usa o classificador e o validador do backend. A regra de referência normaliza acentos e maiúsculas, conta palavras ou expressões distintas de cada setor e retorna `OTHER` quando há empate ou nenhuma correspondência.

Configure a chave da Groq no `.env` da raiz. No diretório `backend/`, rode:

```sh
sh mvnw test -Dtest=ClassificationEvaluationTests -Dticketia.evaluation.split=development
sh mvnw test -Dtest=ClassificationEvaluationTests -Dticketia.evaluation.split=holdout
```

Cada execução consulta a Groq sem acessar PostgreSQL ou RabbitMQ. O intervalo mínimo entre chamadas é de 2.100 ms e pode ser alterado com `-Dticketia.evaluation.interval-ms`. Em caso de HTTP 429, a avaliação tenta novamente até duas vezes por mensagem, respeitando o `Retry-After` quando a espera indicada é de até um minuto. Uma indicação acima de um minuto é registrada como falha. Os arquivos `target/classification-evaluation-<conjunto>.md` e `target/classification-evaluation-<conjunto>.tsv` contêm as métricas e as previsões individuais. A suíte padrão verifica a separação e a distribuição dos exemplos sem consultar a Groq. [Limites da Groq](https://console.groq.com/docs/rate-limits)

A acurácia, a precisão, o recall e o F1 usam a categoria prevista. Uma resposta válida com pedido de revisão contribui para as métricas de categoria e reduz a cobertura do encaminhamento automático. Falhas do provedor e respostas inválidas entram na contagem de erros. A latência mede a decisão local por palavras-chave ou a última tentativa de chamada à IA com a validação. A espera entre chamadas, a fila e a persistência ficam fora da medição.

### Resultado da avaliação

Rodada de 28/11/2026 com `openai/gpt-oss-20b` na Groq e o prompt v1 do TicketIA, usando as mesmas 160 mensagens reservadas para os dois classificadores.

| Classificador | Acurácia | Latência média | Mediana | p95 |
| --- | ---: | ---: | ---: | ---: |
| IA | 83,13% (133/160) | 728,139 ms | 682,828 ms | 1.076,303 ms |
| Palavras-chave | 32,50% (52/160) | 0,192 ms | 0,101 ms | 0,291 ms |

| Setor (32 mensagens cada) | Precisão IA | Recall IA | F1 IA | Precisão palavras-chave | Recall palavras-chave | F1 palavras-chave |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `FINANCE` | 100,00% | 87,50% | 93,33% | 87,50% | 21,88% | 35,00% |
| `ACCOUNT_ACCESS` | 100,00% | 93,75% | 96,77% | 100,00% | 9,38% | 17,14% |
| `CANCELLATION` | 93,94% | 96,88% | 95,38% | 66,67% | 12,50% | 21,05% |
| `SUPPORT` | 56,14% | 100,00% | 71,91% | 85,71% | 18,75% | 30,77% |
| `OTHER` | 100,00% | 37,50% | 54,55% | 23,53% | 100,00% | 38,10% |

- A IA classificou 20 das 32 mensagens de `OTHER` como `SUPPORT`. Esse par respondeu por 20 dos 27 erros de categoria. Uma pergunta sobre as cidades com escritório presencial é um exemplo (`holdout-130`). Houve também confusões entre recuperação de acesso e suporte (2), entre devolução de valores e cancelamento (2) e entre questões financeiras e suporte (2).
- A regra retornou `OTHER` em 136 casos. Foram 104 erros desse tipo, sobretudo em recuperação de acesso e cancelamento, com 28 casos de cada. A frase “A partir do mês que vem quero parar de usar o serviço” foi um pedido de cancelamento que ficou sem correspondência na regra (`holdout-065`).
- Na triagem automática, a IA encaminhou 152 chamados e acertou o setor de 126 deles (82,89% dos encaminhados). Pediu revisão em 8 casos. A rodada fez 61 retentativas após HTTP 429 e completou as 160 classificações com respostas válidas.

As métricas descrevem uma rodada sobre exemplos fictícios com distribuição balanceada. A frequência de cada setor e os tempos de fila em operação ficam fora dessa medição.
