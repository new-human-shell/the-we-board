package org.weboard.core;

/** Text offered for insertion. Comments are displayed but never inserted. */
public final class Candidate {
    public final String trigger;
    public final String output;
    public final String comment;
    public final boolean exact;
    public final boolean protoSinaitic;
    /** Word predictions take normal spacing and never contribute to mapping usage. */
    public final boolean word;
    /** An explicit emoji choice replaces only the current token. */
    public final boolean emoji;

    public static Candidate word(String trigger, String output, boolean correct) {
        return new Candidate(trigger, output, "", correct, false, true, false);
    }

    public static Candidate emoji(String trigger, String output, String name) {
        return new Candidate(trigger, output, name, false, false, false, true);
    }

    public Candidate(String trigger, String output, String comment, boolean exact) {
        this(trigger, output, comment, exact, false);
    }

    Candidate(String trigger, String output, String comment, boolean exact, boolean protoSinaitic) {
        this(trigger, output, comment, exact, protoSinaitic, false, false);
    }

    private Candidate(String trigger, String output, String comment, boolean exact, boolean protoSinaitic,
                      boolean word, boolean emoji) {
        this.trigger = trigger;
        this.output = output;
        this.comment = comment;
        this.exact = exact;
        this.protoSinaitic = protoSinaitic;
        this.word = word;
        this.emoji = emoji;
    }

    public String identity() {
        return Entry.identity(trigger, output);
    }

    @Override public String toString() {
        return trigger + " → " + output;
    }
}
