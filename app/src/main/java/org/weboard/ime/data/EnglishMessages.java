package org.weboard.ime.data;

/** Short forms used in conversation. Expansions are suggestions, never automatic edits. */
final class EnglishMessages {
    private EnglishMessages() {}

    static String expansion(String key) {
        return switch (key) {
            case "pls", "plz" -> "please";
            case "thx", "thnx" -> "thanks";
            case "ty" -> "thank you";
            case "tysm" -> "thank you so much";
            case "np" -> "no problem";
            case "omw" -> "on my way";
            case "brb" -> "be right back";
            case "btw" -> "by the way";
            case "idk" -> "I don't know";
            case "ikr" -> "I know right";
            case "lmk" -> "let me know";
            case "tbh" -> "to be honest";
            case "fyi" -> "for your information";
            case "imo" -> "in my opinion";
            case "asap" -> "as soon as possible";
            case "rn" -> "right now";
            case "tmrw", "tmr" -> "tomorrow";
            case "msg" -> "message";
            case "bday" -> "birthday";
            case "nvm" -> "never mind";
            case "ttyl" -> "talk to you later";
            case "sry" -> "sorry";
            case "wya" -> "where are you";
            case "hru" -> "how are you";
            case "lol" -> "laughing out loud";
            case "omg" -> "oh my god";
            default -> null;
        };
    }

    static boolean functionWord(String word) {
        return switch (word) {
            case "the", "and", "or", "but", "to", "in", "for", "of", "with", "at", "by", "from", "on",
                    "his", "her", "our", "my", "your", "their", "its", "this", "that", "these", "those",
                    "you", "it", "they", "he", "she", "we", "are", "was", "were", "is", "will" -> true;
            default -> false;
        };
    }

    // Only unambiguous left halves of a run-on phrase. Never reinterpret
    // independent words such as "were", "well", "its", "ill" or "shell".
    static String contraction(String key) {
        return switch (key) {
            case "im" -> "i'm";
            case "ive" -> "i've";
            case "youre" -> "you're";
            case "weve" -> "we've";
            case "youve" -> "you've";
            case "theyre" -> "they're";
            case "dont" -> "don't";
            case "cant" -> "can't";
            case "wont" -> "won't";
            case "didnt" -> "didn't";
            case "doesnt" -> "doesn't";
            case "isnt" -> "isn't";
            case "whats" -> "what's";
            case "thats" -> "that's";
            default -> null;
        };
    }
}
