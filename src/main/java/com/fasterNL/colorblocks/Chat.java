package com.fasterNL.colorblocks;

/**
 * The name in [ColorBlocks] is green on success, red on an error and yellow on a notice. The text is gray, the values
 * white
 */
final class Chat {

    record Value(String text) {
    }

    private Chat() {
    }

    static Value value(Object value) {
        return new Value(String.valueOf(value));
    }

    static Text success(Object... parts) {
        return message(Text.GREEN, parts);
    }

    static Text error(Object... parts) {
        return message(Text.RED, parts);
    }

    /**
     * For an action that did not happen because of the state of the game, not of a wrong input. Also a question in chat
     * or a list
     */
    static Text info(Object... parts) {
        return message(Text.YELLOW, parts);
    }

    private static Text message(int nameColor, Object... parts) {
        Text.Builder builder = Text.builder()
                .add("[", Text.DARK_GRAY)
                .add("ColorBlocks", nameColor)
                .add("] ", Text.DARK_GRAY);
        for (Object part : parts) {
            if (part instanceof Value value) {
                builder.add(value.text(), Text.WHITE);
            } else {
                builder.add(String.valueOf(part), Text.GRAY);
            }
        }
        return builder.build();
    }

    /** "1 display", "5 displays" */
    static String count(int number, String word) {
        return number + " " + word + (number == 1 ? "" : "s");
    }
}
