package com.fasterNL.colorblocks;

import java.util.ArrayList;
import java.util.List;

/**
 * The platform turns it into Adventure components on Paper and into section-sign strings on Spigot, the rest of the
 * plugin touches neither API
 */
final class Text {

    static final int NO_COLOR = -1;

    static final int DARK_GRAY = 0x555555;
    static final int GRAY = 0xAAAAAA;
    static final int WHITE = 0xFFFFFF;
    static final int GREEN = 0x55FF55;
    static final int RED = 0xFF5555;
    static final int YELLOW = 0xFFFF55;
    static final int AQUA = 0x55FFFF;

    record Span(String text, int rgb) {
    }

    private final List<Span> spans;
    private final boolean upright;
    private final String font;

    private Text(List<Span> spans, boolean upright, String font) {
        this.spans = List.copyOf(spans);
        this.upright = upright;
        this.font = font;
    }

    static Text of(String text) {
        return new Text(List.of(new Span(text, NO_COLOR)), false, null);
    }

    static Text of(String text, int rgb) {
        return new Text(List.of(new Span(text, rgb)), false, null);
    }

    Text then(String text, int rgb) {
        List<Span> more = new ArrayList<>(spans);
        more.add(new Span(text, rgb));
        return new Text(more, upright, font);
    }

    /** Item names and lore are italic in the client unless told otherwise */
    Text upright() {
        return new Text(spans, true, font);
    }

    /** For example colorblocks:pixels */
    Text font(String key) {
        return new Text(spans, upright, key);
    }

    List<Span> spans() {
        return spans;
    }

    boolean isUpright() {
        return upright;
    }

    /** null for the default font */
    String font() {
        return font;
    }

    String plain() {
        StringBuilder out = new StringBuilder();
        for (Span span : spans) {
            out.append(span.text());
        }
        return out.toString();
    }

    static Builder builder() {
        return new Builder();
    }

    /** Does not copy the list on every span: canvases have hundreds */
    static final class Builder {

        private final List<Span> spans = new ArrayList<>();

        Builder add(String text, int rgb) {
            spans.add(new Span(text, rgb));
            return this;
        }

        Text build() {
            return new Text(spans, false, null);
        }
    }
}
