package dev.hwei.google;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Boîte mail de l'utilisateur : recherche, lecture et envoi de mails texte.
 * Gmail en temps normal ({@link GoogleGmailClient}) ; une boîte fictive en mémoire sous le profil {@code demo}.
 */
public interface GmailClient {

    int MAX_RESULTS = 25;
    int MAX_BODY_CHARS = 12_000;
    /** Adresse simple : pas de nom affiché, pas de retour à la ligne (anti-injection d'en-têtes). */
    Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9.-]{1,253}\\.[A-Za-z]{2,63}$");

    record MailSummary(String id, String threadId, String from, String subject, String date, String snippet,
                       boolean unread) {
    }

    record Mail(MailSummary summary, String to, String messageIdHeader, String references, String body) {
    }

    record OutgoingMail(List<String> to, String subject, String body, String inReplyTo, String references,
                        String threadId) {
    }

    /** @param query syntaxe de recherche Gmail (is:unread, from:, newer_than:7d…) */
    List<MailSummary> search(String query, int max);

    Mail read(String id);

    /** @return l'identifiant du mail envoyé */
    String send(OutgoingMail mail);
}
