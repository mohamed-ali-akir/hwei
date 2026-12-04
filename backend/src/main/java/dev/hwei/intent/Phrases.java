package dev.hwei.intent;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Nettoyage des phrases avant les règles rapides (les moments sont analysés par {@code FrenchTime}). */
final class Phrases {

    private Phrases() {
    }

    /** Minuscules, sans accents, apostrophes droites, espaces simples. */
    static String normalize(String text) {
        String lower = text.toLowerCase(Locale.FRENCH).replace('’', '\'').replace('`', '\'');
        String noAccents = Normalizer.normalize(lower, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return noAccents.replaceAll("\\s+", " ").strip();
    }

    /** Supprime « Hwei, », « Hey Hwei », « Hé-Hwei » et la ponctuation finale. */
    static String clean(String text) {
        return text.strip()
                // Le tiret de « Hé-Hwei » est aussi accepté : c'est ainsi que l'écrit la reconnaissance vocale (wake.rs).
                .replaceFirst("(?iu)^(?:(?:hey|h[ée]|ok|dis)[\\s-]*)?hwei\\s*[,:!.-]?\\s*", "")
                // Formules de politesse ramenées à l'impératif : « Tu peux me rappeler de… » → « rappelle-moi de… ».
                .replaceFirst("(?iu)^(?:est-ce que )?(?:tu peux|tu pourrais|peux-tu|pourrais-tu|tu veux bien|tu voudrais bien)"
                        + "\\s+me rappeler\\b", "rappelle-moi")
                .replaceFirst("(?iu)^(?:est-ce que )?(?:tu peux|tu pourrais|peux-tu|pourrais-tu|tu veux bien)\\s+me pr[ée]venir\\b",
                        "préviens-moi")
                .replaceFirst("(?iu)\\s*,?\\s*s'il te pla[îi]t\\s*", " ")
                .replaceFirst("[\\s?]+$", "")
                .replaceFirst("[\\s.!]+$", "")
                .strip();
    }

    /** Première lettre en majuscule, ponctuation finale retirée. */
    static String title(String text) {
        String t = text.strip().replaceFirst("[\\s.!,;:]+$", "").strip();
        if (t.isEmpty()) {
            return t;
        }
        return t.substring(0, 1).toUpperCase(Locale.FRENCH) + t.substring(1);
    }

    /** Une demande composée (« … et envoie un mail ») doit aller à l'IA, qui sait tout traiter. */
    static boolean isCompound(String text) {
        return Pattern.compile("\\s(?:et|puis|ensuite)\\s+(?:aussi\\s+)?(?:envoie|ajoute|ouvre|rappelle|cree|crée|"
                + "programme|lance|supprime|ecris|écris|reponds|réponds|mets|note|cherche|lis)\\b",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).find();
    }
}
