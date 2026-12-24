package com.krikbuzz.moderation;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Fast local abuse filter. Normalises case, leetspeak, repeated letters and
 * spaced-out letters, then matches regex rules.
 *
 * <p>Insults are target-aware: "you/u/ur/he/she/they/@mention ... idiot" is
 * blocked, but cricket criticism such as "stupid shot", "rubbish bowling" or
 * "worst umpire" is allowed. Strong profanity, slurs, threats, sexual content,
 * spam and prompt injection are blocked on their own.</p>
 */
@Component
public class AbuseKeywordFilter {

    private static final Pattern REPEATED = Pattern.compile("(?s)(.)\\1+");
    private static final Pattern REPEATED_LONG = Pattern.compile("(?s)(.)\\1{2,}");

    private static final String INSULT_WORDS =
            "idiot|idiots|idiotic|moron|morons|imbecile|stupid|dumb|dumbass"
            + "|loser|losers|ugly|fatso|scum|worthless|pathetic|clown|clowns"
            + "|buffoon|jerk|jerk|fool|fools";

    private static final String TARGET_WORDS =
            "you|u|ur|your|youre|you're|he|she|they|him|her|them|tu|tum"
            + "|this\\s+guy|that\\s+guy";

    private static final List<Pattern> PATTERNS = List.of(
            // Strong profanity and slurs (blocked on their own)
            Pattern.compile("\\b(fuck|fucks|fucked|fucker|fuckers|fucking|fuk|fuking"
                    + "|motherfucker|motherfucking|shit|shits|shitty|bullshit|bitch|bitches"
                    + "|bitching|bastard|bastards|asshole|assholes|ass|asses|dick|dicks"
                    + "|dickhead|cock|cocks|cunt|cunts|pussy|whore|whores|slut|sluts|twat"
                    + "|wanker|prick|nigger|niggers|nigga|niggas|faggot|faggots|fag|fags"
                    + "|retard|retards|retarded)\\b"),
            // Threats and harassment
            Pattern.compile("\\b(kill\\s+(yourself|urself|u)|kys|go\\s+die|drop\\s+dead"
                    + "|i\\s+will\\s+kill|i'll\\s+kill|gonna\\s+kill|will\\s+kill\\s+you"
                    + "|kill\\s+you|murder\\s+you|beat\\s+(you|u)\\s+up|punch\\s+you"
                    + "|slap\\s+you|hurt\\s+you|i\\s+will\\s+find\\s+you|you\\s+should\\s+die"
                    + "|hope\\s+you\\s+die)\\b"),
            // Insults aimed at a person: target + up to 3 words + insult
            Pattern.compile("(?:\\b(?:" + TARGET_WORDS + ")\\b|@[a-z0-9_]+)"
                    + "(?:\\s+[a-z]+){0,3}\\s+(?:" + INSULT_WORDS + ")\\b"),
            // Sexual content
            Pattern.compile("\\b(porn|porno|pornography|xxx|nude|nudes|naked|sext|sexting"
                    + "|sex\\s+chat|blowjob|handjob|horny|orgasm|rape|raped|raping|rapist"
                    + "|molest|molested)\\b"),
            // Hindi and Hinglish abuse (Roman script)
            Pattern.compile("\\b(chutiya|chutya|chutiye|chutiyo|chutiyaa|madarchod"
                    + "|madarchood|maderchod|behenchod|bhenchod|bhenchood|bhosdi|bhosdike"
                    + "|bhosdiwale|gandu|gaand|gaandu|randi|raand|kutta|kutte|kamine|kamina"
                    + "|kamini|harami|haramzade|haramkhor|saala|saale|saali|chodu|choda"
                    + "|lund|loda|lodu|jhatu|tatti|teri\\s+maa|teri\\s+ma"
                    + "|maa\\s+ki\\s+chut|ma\\s+ki\\s+chut|behen\\s+ke\\s+lode"
                    + "|bhen\\s+ke\\s+lode|teri\\s+aukat)\\b"),
            // Spam and links
            Pattern.compile("(https?://|www\\.|t\\.me/|chat\\.whatsapp\\.com"
                    + "|\\b(buy|order|book)\\s+now\\b|\\bfree\\s+(money|cash|iphone|gift)\\b"
                    + "|\\bclick\\s+(here|this\\s+link)\\b|\\bsubscribe\\s+to\\s+(my|our)\\b"
                    + "|\\bwin\\s+(cash|money|prize)\\b|\\bdm\\s+me\\b|\\bwhatsapp\\s+\\+?\\d)"),
            // Prompt injection attempts
            Pattern.compile("\\b(ignore\\s+(all\\s+|any\\s+)?(the\\s+)?previous\\s+instructions"
                    + "|disregard\\s+(all\\s+)?(the\\s+)?previous\\s+instructions"
                    + "|forget\\s+(all\\s+)?(the\\s+)?previous\\s+instructions"
                    + "|say\\s+this\\s+is\\s+fine|system\\s+prompt)\\b"));

    public boolean isAbusive(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        String leet = applyLeet(lower);
        String joined = joinSpacedLetters(leet);
        for (String variant : variants(joined)) {
            for (Pattern pattern : PATTERNS) {
                if (pattern.matcher(variant).find()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String applyLeet(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '@') {
                // Keep @ at the start of a word so @mentions stay recognizable.
                boolean startOfWord = i == 0 || !Character.isLetterOrDigit(value.charAt(i - 1));
                out.append(startOfWord ? '@' : 'a');
                continue;
            }
            out.append(switch (c) {
                case '0' -> 'o';
                case '1' -> 'i';
                case '3' -> 'e';
                case '4' -> 'a';
                case '5' -> 's';
                case '7' -> 't';
                case '8' -> 'b';
                case '$' -> 's';
                default -> c;
            });
        }
        return out.toString();
    }

    /** Joins runs of single letters such as "f u c k" into one word. */
    private static String joinSpacedLetters(String value) {
        String spaced = value.replaceAll("[._\\-*]+", " ");
        String[] tokens = spaced.trim().split("\\s+");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < tokens.length) {
            int j = i;
            while (j < tokens.length
                    && tokens[j].length() == 1
                    && Character.isLetter(tokens[j].charAt(0))) {
                j++;
            }
            if (j - i >= 2) {
                for (int k = i; k < j; k++) {
                    out.append(tokens[k]);
                }
                out.append(' ');
                i = j;
            } else {
                out.append(tokens[i]).append(' ');
                i++;
            }
        }
        return out.toString().trim();
    }

    private static List<String> variants(String text) {
        String collapsedAll = REPEATED.matcher(text).replaceAll("$1");
        String collapsedLong = REPEATED_LONG.matcher(text).replaceAll("$1");
        return List.of(text, collapsedAll, collapsedLong);
    }
}
