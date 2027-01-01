package com.ticketia.backend.modules.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;

import com.openai.errors.OpenAIException;
import com.openai.errors.OpenAIServiceException;
import com.ticketia.backend.config.ai.AiConfiguration;
import com.ticketia.backend.modules.classification.AiClassifier;
import com.ticketia.backend.modules.department.Department;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Testa os dados de avaliação e compara a IA com o classificador por palavras-chave.
 */
class ClassificationEvaluationTests {

    private static final int MAX_RATE_LIMIT_RETRIES = 2;

    /**
     * Mensagem de avaliação com o setor esperado.
     */
    private record Example(String id, Department expected, String message) {
    }

    /**
     * Sinaliza que a cota do provedor acabou e que a avaliação deve parar.
     */
    private static class QuotaExhaustedException extends RuntimeException {
    }

    /**
     * Garante que os dois conjuntos têm a mesma quantidade por setor e nenhuma mensagem vazia ou repetida.
     */
    @Test
    void keepsBothSplitsBalancedAndMessagesUnique() throws IOException {
        var development = load("development");
        var holdout = load("holdout");
        for (var department : Department.values()) {
            assertThat(development.stream().filter(row -> row.expected() == department)).hasSize(8);
            assertThat(holdout.stream().filter(row -> row.expected() == department)).hasSize(32);
        }
        var messages = List.of(development, holdout).stream()
                .flatMap(List::stream).map(Example::message).toList();
        assertThat(messages).allMatch(message -> !message.isBlank()).doesNotHaveDuplicates();
    }

    /**
     * Garante que as palavras-chave ignoram acentos, exigem palavras inteiras e tratam empates como OTHER.
     */
    @Test
    void keywordBaselineMatchesWholeWordsAndResolvesTiesAsOther() {
        var classifier = new KeywordClassifier();
        assertThat(classifier.classify("À cobrança!")).isEqualTo(Department.FINANCE);
        assertThat(classifier.classify("LOGIN.")).isEqualTo(Department.ACCOUNT_ACCESS);
        assertThat(classifier.classify("O pagamento e o login")).isEqualTo(Department.OTHER);
        assertThat(classifier.classify("Enviei pelo aplicativo um pixel verde")).isEqualTo(Department.OTHER);
    }

    /**
     * Garante que a retomada mantém as respostas, refaz as falhas e recusa outra versão do classificador.
     */
    @Test
    void resumesAnsweredPredictionsOnlyForTheSameVersion() throws IOException {
        String split = "resume-test";
        var answered = new ClassificationEvaluationReport.Prediction(Department.FINANCE, "ROUTED", 0, 12.5, 1);
        var failed = new ClassificationEvaluationReport.Prediction(null, "PROVIDER_ERROR", 0, 3, 0);
        try {
            try (var report = new ClassificationEvaluationReport(split, "model", "v1", false)) {
                report.add("a", Department.FINANCE, "Cobrança", Department.FINANCE, 0.1, answered);
                report.add("b", Department.OTHER, "Elogio", Department.OTHER, 0.1, failed);
            }
            assertThatThrownBy(() -> new ClassificationEvaluationReport(split, "model", "v2", true))
                    .isInstanceOf(IllegalStateException.class);
            for (int run = 0; run < 2; run++) {
                try (var report = new ClassificationEvaluationReport(split, "model", "v1", true)) {
                    assertThat(report.size()).isEqualTo(1);
                    assertThat(report.contains("a")).isTrue();
                    assertThat(report.contains("b")).isFalse();
                }
            }
        } finally {
            Files.deleteIfExists(Path.of("backend", "target", "classification-evaluation-" + split + ".tsv"));
        }
    }

    /**
     * Avalia o classificador de produção com o provedor real e gera o relatório comparativo.
     * Só roda quando ticketia.evaluation.split informa o conjunto de mensagens.
     * Se a cota acabar, para sem gerar o resumo; ticketia.evaluation.resume=true continua de onde parou.
     */
    @Test
    @EnabledIfSystemProperty(named = "ticketia.evaluation.split", matches = "development|holdout")
    void comparesProductionClassifierWithKeywords() throws IOException, InterruptedException {
        String split = System.getProperty("ticketia.evaluation.split");
        long interval = Duration.ofMillis(Long.getLong("ticketia.evaluation.interval-ms", 2100)).toNanos();
        assertThat(interval).isNotNegative();
        var examples = load(split);
        Collections.shuffle(examples, new Random(42));
        var keywords = new KeywordClassifier();
        var validator = new ClassificationValidator(JsonMapper.builder().build());

        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("ai");
            new ConfigDataApplicationContextInitializer().initialize(context);
            context.register(AiConfiguration.class, AiClassifier.class);
            context.refresh();
            var classifier = context.getBean(AiClassifier.class);
            String model = context.getEnvironment().getRequiredProperty("ticketia.ai.model");
            try (var report = new ClassificationEvaluationReport(split, model, classifierVersion(model),
                    Boolean.getBoolean("ticketia.evaluation.resume"))) {
                long previousStart = System.nanoTime() - interval;
                for (var example : examples) {
                    if (report.contains(example.id())) {
                        continue;
                    }
                    long start = System.nanoTime();
                    var baseline = keywords.classify(example.message());
                    double baselineMs = elapsedMs(start);

                    long wait = interval - (System.nanoTime() - previousStart);
                    if (wait > 0) {
                        Thread.sleep(Duration.ofNanos(wait));
                    }
                    ClassificationEvaluationReport.Prediction prediction;
                    try {
                        prediction = predict(classifier, validator, example.message(), interval);
                    } catch (QuotaExhaustedException exhausted) {
                        System.out.printf("Provider quota exhausted: %d of %d answered. "
                                + "Run again later with -Dticketia.evaluation.resume=true%n", report.size(), examples.size());
                        return;
                    }
                    previousStart = prediction.startedAt();
                    report.add(example.id(), example.expected(), example.message(), baseline, baselineMs, prediction);
                }
                report.writeSummary();
            }
        }
    }

    /**
     * Obtém a previsão da IA, repetindo até duas vezes em HTTP 429 e registrando outros erros como falha.
     * Esperas acima de um minuto indicam cota esgotada e interrompem a avaliação.
     */
    private static ClassificationEvaluationReport.Prediction predict(
            AiClassifier classifier, ClassificationValidator validator, String message, long interval)
            throws InterruptedException {
        int retries = 0;
        while (true) {
            long start = System.nanoTime();
            try {
                return classify(classifier, validator, message, start, retries);
            } catch (OpenAIServiceException failure) {
                if (failure.statusCode() == 429) {
                    long delay = retryDelay(failure);
                    if (delay > Duration.ofMinutes(1).toNanos()) {
                        throw new QuotaExhaustedException();
                    }
                    if (retries < MAX_RATE_LIMIT_RETRIES) {
                        Thread.sleep(Duration.ofNanos(Math.max(delay, interval)));
                        retries++;
                        continue;
                    }
                }
                System.err.println("Classification provider HTTP status: " + failure.statusCode());
                return new ClassificationEvaluationReport.Prediction(null, "PROVIDER_ERROR", start, elapsedMs(start), retries);
            } catch (OpenAIException failure) {
                System.err.println("Classification provider error: " + failure.getClass().getSimpleName());
                return new ClassificationEvaluationReport.Prediction(null, "PROVIDER_ERROR", start, elapsedMs(start), retries);
            }
        }
    }

    /**
     * Identifica o classificador avaliado por um hash do modelo, da classe com o prompt e do schema.
     */
    private static String classifierVersion(String model) {
        try (var prompt = AiClassifier.class.getResourceAsStream("AiClassifier.class");
                var schema = new ClassPathResource("contracts/classification-v1.schema.json").getInputStream()) {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(model.getBytes(StandardCharsets.UTF_8));
            digest.update(prompt.readAllBytes());
            digest.update(schema.readAllBytes());
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * Lê em nanossegundos a espera pedida em retry-after, assumindo 5 segundos se ausente ou inválida.
     */
    private static long retryDelay(OpenAIServiceException failure) {
        var values = failure.headers().values("retry-after");
        if (values.isEmpty()) {
            return Duration.ofSeconds(5).toNanos();
        }
        try {
            return (long) (Double.parseDouble(values.getFirst()) * 1_000_000_000);
        } catch (NumberFormatException invalidHeader) {
            return Duration.ofSeconds(5).toNanos();
        }
    }

    /**
     * Classifica e valida uma mensagem, convertendo o resultado em previsão.
     */
    private static ClassificationEvaluationReport.Prediction classify(AiClassifier classifier,
            ClassificationValidator validator, String message, long start, int retries) {
        var result = validator.validate(classifier.classify(message)).orElse(null);
        if (result == null) {
            return new ClassificationEvaluationReport.Prediction(null, "INVALID_RESPONSE", start, elapsedMs(start), retries);
        }
        var category = Department.valueOf(result.get("category").asString());
        String outcome = result.get("requires_review").asBoolean() ? "NEEDS_REVIEW" : "ROUTED";
        return new ClassificationEvaluationReport.Prediction(category, outcome, start, elapsedMs(start), retries);
    }

    /**
     * Carrega os exemplos do arquivo TSV do conjunto informado.
     */
    private static List<Example> load(String split) throws IOException {
        var file = new ClassPathResource("evaluation/" + split + ".tsv");
        try (var reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            assertThat(reader.readLine()).isEqualTo("department\tmessage");
            var examples = new ArrayList<Example>();
            for (String line; (line = reader.readLine()) != null;) {
                String[] fields = line.split("\t", -1);
                assertThat(fields).hasSize(2);
                var department = Department.valueOf(fields[0]);
                String id = "%s-%03d".formatted(split, examples.size() + 1);
                examples.add(new Example(id, department, fields[1]));
            }
            return examples;
        }
    }

    /**
     * Calcula os milissegundos decorridos desde o instante informado.
     */
    private static double elapsedMs(long start) {
        return (System.nanoTime() - start) / 1_000_000.0;
    }
}
