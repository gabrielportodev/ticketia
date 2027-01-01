package com.ticketia.backend.modules.ticket;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.ticketia.backend.modules.department.Department;

/**
 * Gera o relatório que compara a IA com o classificador por palavras-chave.
 */
final class ClassificationEvaluationReport implements AutoCloseable {

    /**
     * Previsão da IA para uma mensagem, com desfecho, latência e novas tentativas após HTTP 429.
     */
    record Prediction(Department department, String outcome, long startedAt, double latencyMs, int rateLimitRetries) {
    }

    /**
     * Resultado de um exemplo nos dois classificadores.
     */
    private record Result(String id, Department expected, String message, Department baseline, double baselineMs,
            Prediction prediction) {
    }

    /**
     * Par formado pelo setor esperado e pelo setor previsto incorretamente.
     */
    private record Confusion(Department expected, Department predicted) {
    }

    private static final String HEADER =
            "id\texpected\tkeyword\tkeyword_ms\tmodel\tmodel_outcome\tmodel_ms\t429_retries\tmessage";

    private final List<Result> results = new ArrayList<>();
    private final Instant startedAt = Instant.now();
    private final Path summaryPath;
    private final BufferedWriter predictions;
    private final String split;
    private final String model;

    /**
     * Prepara os arquivos de saída e remove o resumo anterior.
     * Ao retomar, mantém as respostas já obtidas e descarta as falhas do provedor, que serão refeitas.
     */
    ClassificationEvaluationReport(String split, String model, String version, boolean resume) throws IOException {
        this.split = split;
        this.model = model;
        Path target = Path.of("backend", "target");
        Files.createDirectories(target);
        String name = "classification-evaluation-" + split;
        summaryPath = target.resolve(name + ".md");
        Files.deleteIfExists(summaryPath);
        Path predictionsPath = target.resolve(name + ".tsv");
        var previous = resume && Files.exists(predictionsPath)
                ? readAnswered(predictionsPath, version) : List.<Result>of();
        predictions = Files.newBufferedWriter(predictionsPath);
        predictions.write(versionLine(version) + "\n" + HEADER + "\n");
        predictions.flush();
        for (var row : previous) {
            add(row.id(), row.expected(), row.message(), row.baseline(), row.baselineMs(), row.prediction());
        }
    }

    /**
     * Informa se o exemplo já tem resultado neste relatório.
     */
    boolean contains(String id) {
        return results.stream().anyMatch(row -> row.id().equals(id));
    }

    /**
     * Retorna a quantidade de exemplos com resultado.
     */
    int size() {
        return results.size();
    }

    /**
     * Lê as respostas de uma execução anterior, recusando arquivos gerados com outro prompt, schema ou modelo.
     */
    private static List<Result> readAnswered(Path path, String version) throws IOException {
        var lines = Files.readAllLines(path);
        if (lines.size() < 2 || !lines.getFirst().equals(versionLine(version)) || !lines.get(1).equals(HEADER)) {
            throw new IllegalStateException("Cannot resume " + path + ": prompt, schema or model has changed");
        }
        return lines.stream().skip(2).map(line -> line.split("\t", -1))
                .filter(fields -> !fields[5].equals("PROVIDER_ERROR"))
                .map(fields -> new Result(fields[0], Department.valueOf(fields[1]), fields[8],
                        Department.valueOf(fields[2]), Double.parseDouble(fields[3]),
                        new Prediction(fields[4].equals("NO_PREDICTION") ? null : Department.valueOf(fields[4]),
                                fields[5], 0, Double.parseDouble(fields[6]), Integer.parseInt(fields[7]))))
                .toList();
    }

    /**
     * Monta a linha que identifica a versão do classificador no TSV.
     */
    private static String versionLine(String version) {
        return "# version " + version;
    }

    /**
     * Registra o resultado de um exemplo e já o grava no TSV, para não perdê-lo se a execução parar.
     */
    void add(String id, Department expected, String message, Department baseline, double baselineMs,
            Prediction prediction) throws IOException {
        results.add(new Result(id, expected, message, baseline, baselineMs, prediction));
        predictions.write(String.format(Locale.ROOT, "%s\t%s\t%s\t%.6f\t%s\t%s\t%.6f\t%d\t%s%n",
                id, expected, baseline, baselineMs, label(prediction.department()), prediction.outcome(),
                prediction.latencyMs(), prediction.rateLimitRetries(), message));
        predictions.flush();
    }

    /**
     * Gera o resumo em Markdown com as métricas dos dois classificadores e os desfechos da IA.
     */
    void writeSummary() throws IOException {
        var summary = new StringBuilder("# Avaliação da classificação\n\n");
        summary.append("Conjunto `%s` com %d mensagens. Modelo `%s`, prompt v2. Início em `%s` (UTC).%n%n"
                .formatted(split, results.size(), model, startedAt));
        summary.append("Acurácia e métricas por setor usam a categoria válida, inclusive quando a IA pede revisão. "
                + "Falhas do provedor e respostas inválidas contam como erros na acurácia e no recall do setor esperado.\n\n");
        appendMetrics(summary, "Palavras-chave", Result::baseline, results.stream().map(Result::baselineMs).toList());
        appendMetrics(summary, "IA", row -> row.prediction().department(),
                results.stream().map(row -> row.prediction().latencyMs()).toList());

        long routed = countOutcome("ROUTED");
        long routedCorrectly = results.stream().filter(row -> row.prediction().outcome().equals("ROUTED"))
                .filter(row -> row.expected() == row.prediction().department()).count();
        summary.append("### Encaminhamento pela IA\n\n");
        summary.append("""
                - A IA encaminhou automaticamente %d de %d chamados (%s).
                - Desses, %d de %d foram para o setor correto (%s).
                - O modelo pediu revisão em %d chamados.
                - O validador encontrou %d respostas inválidas.
                - O provedor falhou em %d chamadas.
                - A avaliação fez %d novas tentativas após HTTP 429.
                """.formatted(routed, results.size(), percentage(routed, results.size()), routedCorrectly, routed,
                percentage(routedCorrectly, routed), countOutcome("NEEDS_REVIEW"), countOutcome("INVALID_RESPONSE"),
                countOutcome("PROVIDER_ERROR"), results.stream().mapToInt(row -> row.prediction().rateLimitRetries()).sum()));
        Files.writeString(summaryPath, summary);
        System.out.println("Evaluation report: " + summaryPath);
    }

    /**
     * Fecha o arquivo TSV de previsões.
     */
    @Override
    public void close() throws IOException {
        predictions.close();
    }

    /**
     * Acrescenta ao resumo a acurácia, a latência, as métricas por setor e as cinco maiores confusões.
     */
    private void appendMetrics(StringBuilder summary, String name, Function<Result, Department> classifier,
            List<Double> latencies) {
        long correct = results.stream().filter(row -> row.expected() == classifier.apply(row)).count();
        var sorted = latencies.stream().sorted().toList();
        summary.append("## ").append(name).append("\n\n");
        summary.append(String.format(Locale.ROOT,
                "Acurácia geral de %s (%d/%d). Latência média de %.3f ms, mediana de %.3f ms e p95 de %.3f ms.%n%n",
                percentage(correct, results.size()), correct, results.size(),
                sorted.stream().mapToDouble(Double::doubleValue).average().orElseThrow(),
                percentile(sorted, 0.50), percentile(sorted, 0.95)));

        summary.append("| Setor | Exemplos | Previstos | Precisão | Recall | F1 |\n");
        summary.append("| --- | ---: | ---: | ---: | ---: | ---: |\n");
        for (var department : Department.values()) {
            long expected = results.stream().filter(row -> row.expected() == department).count();
            long predicted = results.stream().filter(row -> classifier.apply(row) == department).count();
            long matched = results.stream().filter(row -> row.expected() == department)
                    .filter(row -> classifier.apply(row) == department).count();
            summary.append("| %s | %d | %d | %s | %s | %s |%n".formatted(department, expected, predicted,
                    percentage(matched, predicted), percentage(matched, expected), percentage(2 * matched, expected + predicted)));
        }
        summary.append("\n");

        var errors = results.stream().filter(row -> row.expected() != classifier.apply(row))
                .collect(Collectors.groupingBy(row -> new Confusion(row.expected(), classifier.apply(row))));
        if (errors.isEmpty()) {
            summary.append("Nenhum erro de categoria.\n\n");
            return;
        }

        summary.append("Confusões mais frequentes, com um exemplo por par de categorias.\n\n");
        errors.entrySet().stream()
                .sorted(Comparator.<Map.Entry<Confusion, List<Result>>>comparingInt(entry -> entry.getValue().size())
                        .reversed().thenComparing(entry -> entry.getKey().expected().name())
                        .thenComparing(entry -> label(entry.getKey().predicted())))
                .limit(5)
                .forEach(entry -> {
                    var confusion = entry.getKey();
                    var example = entry.getValue().getFirst();
                    summary.append("- %s → %s (%d). %s — %s%n".formatted(confusion.expected(),
                            label(confusion.predicted()), entry.getValue().size(), example.id(), example.message()));
                });
        summary.append("\n");
    }

    /**
     * Conta quantas previsões terminaram com o desfecho informado.
     */
    private long countOutcome(String outcome) {
        return results.stream().filter(row -> row.prediction().outcome().equals(outcome)).count();
    }

    /**
     * Calcula o percentil de uma lista já ordenada.
     */
    private static double percentile(List<Double> sorted, double fraction) {
        return sorted.get((int) Math.ceil(fraction * sorted.size()) - 1);
    }

    /**
     * Formata a proporção como porcentagem, usando um travessão quando o denominador é zero.
     */
    private static String percentage(long numerator, long denominator) {
        return denominator == 0 ? "—" : String.format(Locale.ROOT, "%.2f%%", 100.0 * numerator / denominator);
    }

    /**
     * Retorna o nome do setor ou NO_PREDICTION quando não houve previsão.
     */
    private static String label(Department department) {
        return department == null ? "NO_PREDICTION" : department.name();
    }
}
