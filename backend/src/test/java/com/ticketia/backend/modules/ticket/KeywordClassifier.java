package com.ticketia.backend.modules.ticket;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.ticketia.backend.modules.department.Department;

/**
 * Classificador simples por palavras-chave, usado como referência na avaliação da IA.
 */
final class KeywordClassifier {

    private static final Map<Department, List<String>> KEYWORDS = Map.of(
            Department.FINANCE, List.of("cobranca", "boleto", "nota fiscal", "cartao", "reembolso", "estorno",
                    "comprovante", "pagamento", "fatura", "pix"),
            Department.ACCOUNT_ACCESS, List.of("senha", "login", "codigo de verificacao", "autenticacao",
                    "cadastro", "entrar na conta", "conta foi bloqueada", "redefinicao"),
            Department.CANCELLATION, List.of("cancelar", "cancelamento", "renovacao automatica", "teste gratuito",
                    "encerrar", "desative o plano", "sem multa"),
            Department.SUPPORT, List.of("relatorio", "relatorios", "travou", "anexo", "csv", "integracao", "sincroniza",
                    "busca", "filtro", "notificacoes", "erro"));
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATORS = Pattern.compile("[^a-z0-9]+");

    /**
     * Retorna o setor com mais palavras-chave na mensagem, ou OTHER se houver empate ou nenhuma.
     * A comparação ignora acentos, pontuação e diferença entre maiúsculas e minúsculas.
     */
    Department classify(String message) {
        String normalized = Normalizer.normalize(message.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        String plain = MARKS.matcher(normalized).replaceAll("");
        String words = " " + SEPARATORS.matcher(plain).replaceAll(" ").strip() + " ";
        int bestScore = 0;
        Department best = Department.OTHER;
        for (var entry : KEYWORDS.entrySet()) {
            int score = (int) entry.getValue().stream()
                    .filter(keyword -> words.contains(" " + keyword + " "))
                    .count();
            if (score > bestScore) {
                bestScore = score;
                best = entry.getKey();
            } else if (score == bestScore) {
                best = Department.OTHER;
            }
        }
        return best;
    }
}
