# TicketIA

## Sobre

O TicketIA recebe mensagens de clientes, gera um protocolo e usa IA para encaminhar cada chamado ao setor responsável ou sinalizá-lo para revisão humana.

O cliente acompanha o atendimento em `/track`, com o protocolo e uma chave de consulta. Em `/staff`, a equipe corrige encaminhamentos, reprocessa falhas, responde e encerra chamados.

![Fila de atendimentos com setor, status e prioridade de cada chamado](assets/linkedin-telas.png)

## Stack

- **Backend:** Java 21, Spring Boot, PostgreSQL e Flyway
- **Frontend:** Next.js, React, TypeScript, Tailwind CSS e shadcn/ui
- **Triagem:** RabbitMQ, Spring AI e Groq

## System Design

![Quadro com a arquitetura do TicketIA e as etapas da classificação](assets/system-design.png)

1. O cliente envia a mensagem pelo portal.
2. A API salva o chamado e o evento na mesma transação, e o cliente recebe o protocolo.
3. A API publica o evento no RabbitMQ.
4. O worker consome o evento da fila.
5. A IA classifica a mensagem, e o worker valida a resposta.
6. O chamado vai para o setor ou para revisão. Se a IA falhar, há até três novas tentativas antes da DLQ.

## Como rodar

Você precisa do Docker Compose v2 e de uma chave da [Groq](https://console.groq.com/keys).

1. Copie o arquivo de configuração:

   ```sh
   cp .env.example .env
   ```

2. No `.env`, preencha a chave da Groq e crie uma conta de atendente:

   ```dotenv
   TICKETIA_AI_API_KEY=sua-chave
   TICKETIA_STAFF_USERS=[{"username":"revisao","password":"troque-esta-senha","reviewer":true}]
   ```

3. Suba o ambiente:

   ```sh
   docker compose up --build -d
   ```

Abra [localhost:3000](http://localhost:3000) para criar um chamado e [localhost:3000/staff](http://localhost:3000/staff) para atendê-lo.

## Avaliação e resultados

A IA foi comparada a uma regra de palavras-chave em 160 mensagens fictícias em português, 32 por setor, separadas das usadas para ajustar o prompt. A avaliação foi concluída em 02/01/2027, com o modelo `openai/gpt-oss-20b`.

| Classificador | Acurácia | Latência média | Mediana | p95 |
| --- | ---: | ---: | ---: | ---: |
| IA | 96,25% (154/160) | 857,012 ms | 760,442 ms | 1.272,537 ms |
| Palavras-chave | 32,50% (52/160) | 0,146 ms | 0,138 ms | 0,234 ms |

| Setor (32 mensagens cada) | Precisão IA | Recall IA | F1 IA | Precisão palavras-chave | Recall palavras-chave | F1 palavras-chave |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `FINANCE` | 100,00% | 96,88% | 98,41% | 87,50% | 21,88% | 35,00% |
| `ACCOUNT_ACCESS` | 100,00% | 93,75% | 96,77% | 100,00% | 9,38% | 17,14% |
| `CANCELLATION` | 100,00% | 96,88% | 98,41% | 66,67% | 12,50% | 21,05% |
| `SUPPORT` | 84,21% | 100,00% | 91,43% | 85,71% | 18,75% | 30,77% |
| `OTHER` | 100,00% | 93,75% | 96,77% | 23,53% | 100,00% | 38,10% |

- A IA encaminhou 156 chamados sem revisão e acertou o setor de 150 deles (96,15%).
- Os 6 erros foram mensagens de outros setores classificadas como `SUPPORT`.
- A versão anterior do prompt acertou 83,13% nas mesmas mensagens. A melhora veio de definir o que cada setor cobre, depois que aquele resultado mostrou `OTHER` sendo confundido com `SUPPORT`.
- A latência não inclui o tempo de fila nem as esperas por limite de uso da Groq.

## Trade-offs

| Escolha | Por que usei | Custo |
| --- | --- | --- |
| **IA para classificar** | Entende frases que não contêm as palavras esperadas e acerta bem mais que a regra de palavras-chave. | Depende de um serviço externo, com mais latência e limites de uso. |
| **Groq com Spring AI** | Baixo custo e respostas rápidas para classificar cada chamado. | Uma indisponibilidade da Groq interrompe a triagem automática. |
| **RabbitMQ e worker** | O cliente recebe o protocolo sem esperar pela IA, e as falhas ficam em uma DLQ para reprocessamento. | Há mais serviços para operar, e o setor só aparece depois. |
| **Outbox no PostgreSQL** | O chamado e o evento são salvos na mesma transação, então o evento não se perde se o RabbitMQ estiver fora do ar. | Exige consultar a tabela periodicamente e descartar entregas duplicadas. |
| **Três retentativas** | Resolvem falhas rápidas, após 1, 2 e 4 segundos, sem insistir em um serviço fora do ar. | Falhas mais longas exigem reprocessamento manual. |
| **Revisão humana** | Recebe os casos em que a IA pede revisão ou devolve uma resposta inválida. | Parte dos chamados ainda depende da equipe. |
| **Next.js entre o navegador e a API** | O navegador não acessa o backend diretamente, e a sessão do atendente fica em um cookie HTTP-only. | Cada requisição passa por uma camada a mais. |
| **Chave de consulta** | O cliente acompanha o chamado sem criar conta, e o banco guarda só o hash da chave. | Uma chave perdida não pode ser recuperada. |
| **Uma resposta por chamado** | Mantém o fluxo simples: responder encerra o atendimento. | Não há conversa, edição nem reabertura. |
| **Limites de uso em memória** | Contêm abusos sem exigir outro serviço, como o Redis. | A contagem é separada por instância e zera ao reiniciar. |

Em produção, o frontend deve ficar atrás de um proxy que acrescente o IP do cliente ao `X-Forwarded-For`. Sem ele, os limites por IP podem ser contornados.
