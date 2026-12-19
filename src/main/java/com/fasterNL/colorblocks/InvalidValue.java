package com.fasterNL.colorblocks;

/**
 * The message is the short reason: "Invalid radius '20'. Expected an integer from 0 to 12". at() adds the place and the
 * outcome for the log
 */
final class InvalidValue extends IllegalArgumentException {

    private final String key;
    private final String subject;
    private final String expected;

    /** A null value means the key is missing */
    InvalidValue(String key, Object value, String expected) {
        this(key, new Subject(value == null ? "Missing " + key : "Invalid " + key + " '" + value + "'"), expected);
    }

    private InvalidValue(String key, Subject subject, String expected) {
        super(subject.text() + ". Expected " + expected);
        this.key = key;
        this.subject = subject.text();
        this.expected = expected;
    }

    /** "Invalid craft. Expected at least one item" */
    static InvalidValue section(String key, String expected) {
        return new InvalidValue(key, new Subject("Invalid " + key), expected);
    }

    /** "Invalid radius '20' in item 'red_brush'. Expected an integer from 0 to 12; item skipped" */
    String at(String place, String outcome) {
        return subject + " " + place + ". Expected " + expected + "; " + outcome;
    }

    String key() {
        return key;
    }

    /** "Invalid radius '20'" or "Missing color" */
    private record Subject(String text) {
    }
}
