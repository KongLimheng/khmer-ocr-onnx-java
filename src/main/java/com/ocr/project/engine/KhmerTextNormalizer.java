package com.ocr.project.engine;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Canonical Khmer text normalizer matching {@code anaksor.text.normalize}.
 * Reorders Khmer cluster marks (robat, coengs with coeng-RO last, shifters, vowels, signs),
 * composes split vowels, strips invisible formatting characters, and normalizes punctuation.
 */
public final class KhmerTextNormalizer {

    public static final char COENG = '\u17D2';
    private static final char RO = '\u179A';
    private static final char ROBAT = '\u17CC';
    private static final Set<Character> SHIFTERS = Set.of('\u17C9', '\u17CA');

    private static final Set<Character> SIGNS = Set.of(
            '\u17C6', '\u17C7', '\u17C8', '\u17CB', '\u17CD', '\u17CE',
            '\u17CF', '\u17D0', '\u17D1', '\u17D3', '\u17DD');

    private static final Set<Character> INVISIBLE = Set.of(
            '\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF', '\u00AD', '\u17B4', '\u17B5');

    private static final Map<Character, String> CHAR_MAP = Map.ofEntries(
            Map.entry('\u17A3', "\u17A2"),          // deprecated ឣ -> អ
            Map.entry('\u17A4', "\u17A2\u17B6"),    // deprecated ឤ -> អា
            Map.entry('\u17D8', "\u17D4\u179B\u17D4"), // deprecated ៘ -> ។ល។
            Map.entry('\u00A0', " "),
            Map.entry('\u2002', " "),
            Map.entry('\u2003', " "),
            Map.entry('\u2009', " "),
            Map.entry('\u202F', " "),
            Map.entry('\u3000', " "),
            Map.entry('\t', " "),
            Map.entry('\n', " "),
            Map.entry('\r', " "),
            Map.entry('\u2018', "'"),
            Map.entry('\u2019', "'"),
            Map.entry('\u201A', "'"),
            Map.entry('\u2032', "'"),
            Map.entry('\u00B4', "'"),
            Map.entry('`', "'"),
            Map.entry('\u201C', "\""),
            Map.entry('\u201D', "\""),
            Map.entry('\u201E', "\""),
            Map.entry('\u2033', "\""),
            Map.entry('\u2010', "-"),
            Map.entry('\u2011', "-"),
            Map.entry('\u2012', "-"),
            Map.entry('\u2212', "-"),
            Map.entry('\u00B7', "\u2022"),
            Map.entry('\u25CF', "\u2022"),
            Map.entry('\u2026', "...")
    );

    private static final Pattern MULTI_SPACE = Pattern.compile(" {2,}");

    private KhmerTextNormalizer() {
    }

    public static boolean isBase(char c) {
        // Consonants (0x1780..0x17A2) and Independent vowels (0x17A3..0x17B3)
        return c >= '\u1780' && c <= '\u17B3';
    }

    public static boolean isDepVowel(char c) {
        return c >= '\u17B6' && c <= '\u17C5';
    }

    public static boolean isMark(char c) {
        return c == ROBAT || SHIFTERS.contains(c) || isDepVowel(c) || SIGNS.contains(c);
    }

    private static boolean isKhmer(char c) {
        return c >= '\u1780' && c <= '\u17FF';
    }

    public static String normalize(String text) {
        return normalize(text, true);
    }

    public static String normalize(String text, boolean unifyDa) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String nfc = Normalizer.normalize(text, Normalizer.Form.NFC);
        StringBuilder sb = new StringBuilder(nfc.length());
        boolean hasKhmer = false;

        for (int i = 0; i < nfc.length(); i++) {
            char c = nfc.charAt(i);
            if (c >= '\uFF01' && c <= '\uFF5E') {
                c = (char) (c - 0xFEE0);
            }
            if (INVISIBLE.contains(c)) {
                continue;
            }
            String mapped = CHAR_MAP.get(c);
            if (mapped != null) {
                sb.append(mapped);
                for (int j = 0; j < mapped.length(); j++) {
                    if (isKhmer(mapped.charAt(j))) {
                        hasKhmer = true;
                    }
                }
            } else {
                sb.append(c);
                if (isKhmer(c)) {
                    hasKhmer = true;
                }
            }
        }

        String result = sb.toString();
        if (hasKhmer) {
            result = normalizeKhmer(result, unifyDa);
        }
        return MULTI_SPACE.matcher(result).replaceAll(" ").trim();
    }

    public static String normalizeKhmer(String text, boolean unifyDa) {
        StringBuilder out = new StringBuilder(text.length());
        int n = text.length();
        int i = 0;

        while (i < n) {
            char c = text.charAt(i);
            if (!isBase(c)) {
                if (c == COENG && !(i + 1 < n && isBase(text.charAt(i + 1)))) {
                    i++;
                    continue;
                }
                out.append(c);
                i++;
                continue;
            }

            i++;
            List<String> marks = new ArrayList<>();
            while (i < n) {
                char d = text.charAt(i);
                if (d == COENG) {
                    if (i + 1 < n && isBase(text.charAt(i + 1))) {
                        marks.add(String.valueOf(d) + text.charAt(i + 1));
                        i += 2;
                    } else {
                        i++;
                    }
                    continue;
                }
                if (isMark(d)) {
                    marks.add(String.valueOf(d));
                    i++;
                    continue;
                }
                break;
            }

            if (marks.isEmpty()) {
                out.append(c);
            } else {
                out.append(normalizeCluster(c, marks, unifyDa));
            }
        }
        return out.toString();
    }

    private static String normalizeCluster(char base, List<String> marks, boolean unifyDa) {
        String robat = null;
        List<String> coengs = new ArrayList<>();
        String coengRo = null;
        String shifter = null;
        List<Character> vowels = new ArrayList<>();
        List<Character> signs = new ArrayList<>();

        for (String m : marks) {
            if (m.charAt(0) == COENG && m.length() == 2) {
                char sub = m.charAt(1);
                if (unifyDa && sub == '\u178A') { // coeng DA -> coeng TA
                    sub = '\u178F';
                }
                String coeng = String.valueOf(COENG) + sub;
                if (sub == RO) {
                    if (coengRo == null) {
                        coengRo = coeng;
                    }
                } else if (!coengs.contains(coeng)) {
                    coengs.add(coeng);
                }
            } else if (m.length() == 1) {
                char ch = m.charAt(0);
                if (ch == ROBAT) {
                    if (robat == null) {
                        robat = m;
                    }
                } else if (SHIFTERS.contains(ch)) {
                    if (shifter == null) {
                        shifter = m;
                    }
                } else if (isDepVowel(ch)) {
                    if (!vowels.contains(ch)) {
                        vowels.add(ch);
                    }
                } else if (!signs.contains(ch)) {
                    signs.add(ch);
                }
            }
        }

        if (vowels.size() >= 2) {
            composeVowelPair(vowels, '\u17C1', '\u17B8', '\u17BE'); // េ + ី -> ើ
            composeVowelPair(vowels, '\u17C1', '\u17B6', '\u17C4'); // េ + ា -> ោ
        }

        StringBuilder cluster = new StringBuilder();
        cluster.append(base);
        if (robat != null) {
            cluster.append(robat);
        }
        for (String coeng : coengs) {
            cluster.append(coeng);
        }
        if (coengRo != null) {
            cluster.append(coengRo);
        }
        if (shifter != null) {
            cluster.append(shifter);
        }
        for (char v : vowels) {
            cluster.append(v);
        }
        for (char s : signs) {
            cluster.append(s);
        }
        return cluster.toString();
    }

    private static void composeVowelPair(List<Character> vowels, char a, char b, char composed) {
        int ia = vowels.indexOf(a);
        int ib = vowels.indexOf(b);
        if (ia >= 0 && ib >= 0) {
            int insertAt = Math.min(ia, ib);
            vowels.remove(Character.valueOf(a));
            vowels.remove(Character.valueOf(b));
            vowels.add(insertAt, composed);
        }
    }
}
