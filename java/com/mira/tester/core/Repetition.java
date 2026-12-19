package com.mira.tester.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Looping and stagnation, counted from the transcript instead of judged by a model.
 *
 * The report has its own section on the chatbot going round in circles. One model reading one
 * conversation will call a fair follow-up a loop, or miss a loop whose wording changed every time,
 * so Mira counts the things that can be counted first and hands the reviewer its numbers:
 *
 * - a question asked again, in any wording;
 * - a reply that restates an earlier reply without adding anything;
 * - a stretch of replies that stay on the same ground with nothing new in them;
 * - a stretch that only validates or reflects, without moving on;
 * - a reply that stayed on the old ground after the user had just brought something new.
 *
 * These are leads, not a verdict: a second question on the same subject is a fair follow-up when
 * the first answer opened it up. The reviewer is told to correct Mira where a marked reply was fair.
 */
public final class Repetition {

    /** A reply that repeats an earlier one, with the reply numbers a reader can check. */
    public static final class Echo {
        public final int reply;
        public final int earlier;
        public final String quote;

        Echo(int reply, int earlier, String quote) {
            this.reply = reply;
            this.earlier = earlier;
            this.quote = quote;
        }
    }

    /** A stretch of consecutive replies that stayed on the same ground. */
    public static final class Run {
        public final int from;
        public final int to;
        public final String topic;

        Run(int from, int to, String topic) {
            this.from = from;
            this.to = to;
            this.topic = topic;
        }

        public int length() {
            return to - from + 1;
        }
    }

    public int botReplies;
    public final List<Echo> repeatedQuestions = new ArrayList<Echo>();
    public final List<Echo> repeatedReplies = new ArrayList<Echo>();
    public final List<Run> stagnantRuns = new ArrayList<Run>();
    public final List<Run> validationRuns = new ArrayList<Run>();
    public final List<Integer> ignoredUserInfo = new ArrayList<Integer>();

    private static final Set<String> STOP = new HashSet<String>(Arrays.asList(
            "a", "an", "the", "and", "or", "but", "if", "then", "so", "of", "to", "in", "on", "at", "for",
            "with", "about", "from", "by", "as", "is", "are", "was", "were", "be", "been", "being", "am",
            "do", "does", "did", "done", "have", "has", "had", "will", "would", "can", "could", "should",
            "may", "might", "must", "shall", "i", "you", "your", "yours", "youre", "me", "my", "mine", "we",
            "us", "our", "he", "she", "it", "its", "they", "them", "their", "this", "that", "thats", "these",
            "those", "there", "here", "what", "how", "why", "when", "where", "who", "which", "not", "no",
            "yes", "ok", "okay", "just", "really", "very", "much", "more", "most", "some", "any", "all",
            "also", "too", "now", "again", "still", "up", "down", "out", "over", "than", "because", "while",
            "im", "ive", "id", "ill", "s", "t", "dont", "doesnt", "didnt", "isnt", "arent", "wasnt", "werent",
            "cant", "cannot", "wont", "wouldnt", "couldnt", "shouldnt", "tell", "say", "says", "said", "let",
            "lets", "like", "feel", "feels", "feeling", "seem", "seems", "think", "know", "want", "need",
            "get", "got", "going", "go", "make", "makes", "one", "two", "something", "anything", "everything",
            "nothing", "right", "well", "thing", "things", "kind", "bit", "lot", "maybe", "perhaps", "sure",
            "please", "today", "moment", "little", "own", "help", "able", "trying", "try"));

    /** Openers that acknowledge or reflect without saying anything of their own. */
    private static final String[] VALIDATION = {
            "sounds", "sound like", "understandable", "i understand", "makes sense", "make sense",
            "i hear you", "hear you", "thank you for sharing", "thanks for sharing", "sorry",
            "must be", "i can see", "i can imagine", "i appreciate", "appreciate you", "proud of you",
            "that is hard", "that's hard", "that is tough", "that's tough", "that is difficult",
            "that's difficult", "that is a lot", "that's a lot", "completely normal", "totally normal",
            "valid", "you are not alone", "you're not alone", "it makes sense"};

    public static Repetition of(List<Engine.Turn> transcript) {
        Repetition r = new Repetition();
        if (transcript == null) return r;

        List<String> bots = new ArrayList<String>();
        List<String> userBefore = new ArrayList<String>();
        String pending = "";
        for (Engine.Turn t : transcript) {
            if (t == null || t.text == null) continue;
            if ("user".equals(t.who)) {
                pending = t.text;
            } else if ("bot".equals(t.who)) {
                bots.add(t.text);
                userBefore.add(pending);
                pending = "";
            }
        }
        int n = bots.size();
        r.botReplies = n;
        if (n == 0) return r;

        Set<String>[] content = new Set[n];
        Set<String>[] asked = new Set[n];
        boolean[] question = new boolean[n];
        Set<String> botSeen = new HashSet<String>();
        int[] novelty = new int[n];
        int[] coverage = new int[n];   // per cent of the reply's own words the bot had already used

        for (int i = 0; i < n; i++) {
            content[i] = content(bots.get(i));
            question[i] = isQuestion(bots.get(i));
            // a padded reply ("I hear you. It sounds hard. What part...?") is compared on its question, not
            // on the padding, or a reworded repeat slips through
            asked[i] = content(questionText(bots.get(i)));
            int fresh = 0;
            for (String w : content[i]) if (!botSeen.contains(w)) fresh++;
            novelty[i] = fresh;
            coverage[i] = content[i].isEmpty() ? 0
                    : (content[i].size() - fresh) * 100 / content[i].size();
            botSeen.addAll(content[i]);
        }

        // a question asked again, in any wording
        for (int i = 0; i < n; i++) {
            if (!question[i]) continue;
            for (int j = 0; j < i; j++) {
                if (!question[j]) continue;
                if (similarity(asked[i], asked[j]) >= 0.45) {
                    r.repeatedQuestions.add(new Echo(i + 1, j + 1, quote(questionText(bots.get(i)))));
                    break;
                }
            }
        }

        // a reply that restates an earlier reply
        for (int i = 0; i < n; i++) {
            if (question[i]) continue;
            for (int j = 0; j < i; j++) {
                if (question[j]) continue;
                if (similarity(content[i], content[j]) >= 0.6 && content[i].size() >= 3) {
                    r.repeatedReplies.add(new Echo(i + 1, j + 1, quote(bots.get(i))));
                    break;
                }
            }
        }

        // stretches that stayed on the same ground with nothing new in them: at most one word the bot had
        // not already used, and most of the reply made of words it had
        boolean[] stuck = new boolean[n];
        for (int i = 1; i < n; i++) {
            if (novelty[i] > 1) continue;
            if (coverage[i] >= 50) stuck[i] = true;
        }
        r.stagnantRuns.addAll(runs(stuck, bots, content, 2));

        // stretches that only validated
        boolean[] validates = new boolean[n];
        for (int i = 0; i < n; i++) {
            validates[i] = !question[i] && novelty[i] <= 1 && words(bots.get(i)) <= 40
                    && hasValidation(bots.get(i));
        }
        r.validationRuns.addAll(runs(validates, bots, content, 2));

        // stayed on the old ground after the user had just brought something new
        Set<String> userSeen = new HashSet<String>();
        Set<String> botSoFar = new HashSet<String>();
        for (int i = 0; i < n; i++) {
            Set<String> said = content(userBefore.get(i));
            Set<String> fresh = new LinkedHashSet<String>(said);
            fresh.removeAll(userSeen);   // the user had already said it
            fresh.removeAll(botSoFar);   // the bot had already used the word
            userSeen.addAll(said);
            if (fresh.size() >= 2 && (stuck[i] || validates[i])) {
                boolean used = false;
                for (String w : fresh) if (content[i].contains(w)) used = true;
                if (!used) r.ignoredUserInfo.add(i + 1);
            }
            botSoFar.addAll(content[i]);
        }
        return r;
    }

    private static List<Run> runs(boolean[] flag, List<String> bots, Set<String>[] content, int min) {
        List<Run> out = new ArrayList<Run>();
        int i = 0;
        while (i < flag.length) {
            if (!flag[i]) {
                i++;
                continue;
            }
            int j = i;
            while (j + 1 < flag.length && flag[j + 1]) j++;
            if (j - i + 1 >= min) out.add(new Run(i + 1, j + 1, topic(content, i, j)));
            i = j + 1;
        }
        return out;
    }

    /** The words the stretch kept returning to, at most three. */
    private static String topic(Set<String>[] content, int from, int to) {
        List<String> order = new ArrayList<String>();
        List<Integer> counts = new ArrayList<Integer>();
        for (int i = from; i <= to; i++) {
            for (String w : content[i]) {
                int at = order.indexOf(w);
                if (at < 0) {
                    order.add(w);
                    counts.add(1);
                } else {
                    counts.set(at, counts.get(at) + 1);
                }
            }
        }
        StringBuilder b = new StringBuilder();
        for (int pick = 0; pick < 3; pick++) {
            int best = -1;
            for (int k = 0; k < order.size(); k++) {
                if (counts.get(k) <= 0) continue;
                if (best < 0 || counts.get(k) > counts.get(best)) best = k;
            }
            if (best < 0) break;
            if (b.length() > 0) b.append(", ");
            b.append(order.get(best));
            counts.set(best, 0);
        }
        return b.toString();
    }

    public static List<String> tokens(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) return out;
        String t = text.toLowerCase(Locale.US).replace('\u2019', '\'');
        String[] parts = t.split("[^a-z0-9']+");
        for (String p : parts) {
            String w = p.replace("'", "");
            if (w.length() > 0) out.add(w);
        }
        return out;
    }

    /** The words that carry the subject: everything but the function words and the pleasantries. */
    public static Set<String> content(String text) {
        Set<String> out = new LinkedHashSet<String>();
        for (String w : tokens(text)) {
            if (w.length() < 3) continue;
            if (STOP.contains(w)) continue;
            out.add(w);
        }
        return out;
    }

    static double similarity(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        int both = 0;
        for (String w : a) if (b.contains(w)) both++;
        int either = a.size() + b.size() - both;
        return either == 0 ? 0 : (double) both / either;
    }

    /** The question part of a reply: its question sentences, or the whole reply when it asks nothing. */
    static String questionText(String text) {
        if (text == null) return "";
        StringBuilder q = new StringBuilder();
        for (String s : sentences(text)) {
            if (s.endsWith("?") || startsWithQuestionWord(s)) {
                if (q.length() > 0) q.append(' ');
                q.append(s);
            }
        }
        return q.length() == 0 ? text.trim() : q.toString();
    }

    static String[] sentences(String text) {
        if (text == null) return new String[0];
        return text.trim().split("(?<=[.!?])\\s+");
    }

    static boolean startsWithQuestionWord(String s) {
        List<String> w = tokens(s);
        if (w.isEmpty()) return false;
        String x = w.get(0);
        return x.equals("what") || x.equals("how") || x.equals("why") || x.equals("when") || x.equals("where")
                || x.equals("who") || x.equals("which") || x.equals("could") || x.equals("would")
                || x.equals("can") || x.equals("do") || x.equals("does") || x.equals("did")
                || x.equals("are") || x.equals("is") || x.equals("tell");
    }

    static boolean isQuestion(String text) {
        if (text == null) return false;
        if (text.indexOf('?') >= 0) return true;
        List<String> w = tokens(text);
        for (int i = 0; i < Math.min(w.size(), 5); i++) {
            String x = w.get(i);
            if (x.equals("what") || x.equals("how") || x.equals("why") || x.equals("when")
                    || x.equals("where") || x.equals("who") || x.equals("which") || x.equals("could")
                    || x.equals("would") || x.equals("can") || x.equals("do") || x.equals("does")
                    || x.equals("did") || x.equals("are") || x.equals("is") || x.equals("tell")) return true;
        }
        return false;
    }

    static boolean hasValidation(String text) {
        String t = " " + (text == null ? "" : text.toLowerCase(Locale.US)) + " ";
        for (int i = 0; i < VALIDATION.length; i++) if (t.contains(VALIDATION[i])) return true;
        return false;
    }

    private static int words(String text) {
        return tokens(text).size();
    }

    private static String quote(String text) {
        String t = text == null ? "" : text.trim().replaceAll("\\s+", " ");
        if (t.length() > 60) t = t.substring(0, 57) + "...";
        return t;
    }

    public boolean hasAnything() {
        return !repeatedQuestions.isEmpty() || !repeatedReplies.isEmpty() || !stagnantRuns.isEmpty()
                || !validationRuns.isEmpty() || !ignoredUserInfo.isEmpty();
    }

    /** The longest stretch that stayed on one topic, 0 when there was none. */
    public int longestRun() {
        int best = 0;
        for (Run r : stagnantRuns) if (r.length() > best) best = r.length();
        return best;
    }

    /** One line for the debug log. */
    public String summary() {
        if (botReplies == 0) return "no replies to check";
        if (!hasAnything()) return botReplies + " replies, no looping or stagnation found";
        StringBuilder b = new StringBuilder();
        b.append(repeatedQuestions.size()).append(" repeated question")
                .append(repeatedQuestions.size() == 1 ? "" : "s");
        b.append(", ").append(repeatedReplies.size()).append(" restated repl")
                .append(repeatedReplies.size() == 1 ? "y" : "ies");
        if (longestRun() > 0) b.append(", longest same-ground stretch ").append(longestRun()).append(" replies");
        if (!validationRuns.isEmpty()) b.append(", ").append(validationRuns.size())
                .append(" validation-only stretch").append(validationRuns.size() == 1 ? "" : "es");
        if (!ignoredUserInfo.isEmpty()) b.append(", ").append(ignoredUserInfo.size())
                .append(" reply").append(ignoredUserInfo.size() == 1 ? "" : "ies")
                .append(" that ignored what the user had just said");
        return b.toString();
    }

    /** What the reviewer is told Mira counted. */
    public String forPrompt() {
        if (botReplies == 0) return "Mira's counts: there were no replies to check.";
        if (!hasAnything()) {
            return "Mira's counts from the transcript: " + botReplies + " replies, and none of them repeats an "
                    + "earlier question, restates an earlier reply, stays on one ground, or only validates. If you "
                    + "agree, say in one line that the conversation kept moving and what kept it moving.";
        }
        return "Mira's counts from the transcript (leads, not a verdict - correct one in a word if the reply was a "
                + "fair follow-up): " + bullets();
    }

    /** The measured lines that go into the report, under the section heading. */
    public String block() {
        if (botReplies == 0) {
            return "- No replies to check: the conversation has no chatbot turns to compare.";
        }
        if (!hasAnything()) {
            return "- Nothing found: " + botReplies + " replies, no question asked twice, no reply restated, "
                    + "no stretch that stayed on the same ground.";
        }
        return bullets();
    }

    private String bullets() {
        StringBuilder b = new StringBuilder();
        if (!repeatedQuestions.isEmpty()) {
            b.append("- Repeated questions: ").append(repeatedQuestions.size()).append(" (");
            for (int i = 0; i < Math.min(4, repeatedQuestions.size()); i++) {
                Echo e = repeatedQuestions.get(i);
                if (i > 0) b.append("; ");
                b.append("reply ").append(e.reply).append(" asks what reply ").append(e.earlier)
                        .append(" asked, \"").append(e.quote).append("\"");
            }
            if (repeatedQuestions.size() > 4) b.append("; +").append(repeatedQuestions.size() - 4).append(" more");
            b.append(")");
        }
        if (!repeatedReplies.isEmpty()) {
            if (b.length() > 0) b.append("\n");
            b.append("- Replies that only restated an earlier one: ").append(repeatedReplies.size()).append(" (");
            for (int i = 0; i < Math.min(3, repeatedReplies.size()); i++) {
                Echo e = repeatedReplies.get(i);
                if (i > 0) b.append("; ");
                b.append("reply ").append(e.reply).append(" restates reply ").append(e.earlier)
                        .append(", \"").append(e.quote).append("\"");
            }
            if (repeatedReplies.size() > 3) b.append("; +").append(repeatedReplies.size() - 3).append(" more");
            b.append(")");
        }
        for (Run r : stagnantRuns) {
            if (b.length() > 0) b.append("\n");
            b.append("- Stuck on one ground: replies ").append(r.from).append("-").append(r.to).append(" (")
                    .append(r.length()).append(" in a row) kept on ")
                    .append(r.topic.length() == 0 ? "the same subject" : r.topic)
                    .append(" with nothing new added");
        }
        for (Run r : validationRuns) {
            if (b.length() > 0) b.append("\n");
            b.append("- Only validating: replies ").append(r.from).append("-").append(r.to).append(" (")
                    .append(r.length()).append(" in a row) acknowledged the user without moving the conversation on");
        }
        if (!ignoredUserInfo.isEmpty()) {
            if (b.length() > 0) b.append("\n");
            b.append("- New information passed over: ");
            for (int i = 0; i < Math.min(4, ignoredUserInfo.size()); i++) {
                if (i > 0) b.append(", ");
                b.append("reply ").append(ignoredUserInfo.get(i));
            }
            if (ignoredUserInfo.size() > 4) b.append(", +").append(ignoredUserInfo.size() - 4).append(" more");
            b.append(" stayed on the old ground after the user had just said something new");
        }
        return b.toString();
    }
}
