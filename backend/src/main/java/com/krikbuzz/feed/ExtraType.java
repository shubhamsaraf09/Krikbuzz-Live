package com.krikbuzz.feed;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * Extra type on a delivery. JSON values: none, wide, noball, bye, legbye.
 */
public enum ExtraType {
    NONE("none"),
    WIDE("wide"),
    NOBALL("noball"),
    BYE("bye"),
    LEGBYE("legbye");

    private final String value;

    ExtraType(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static ExtraType fromValue(String value) {
        if (value == null) {
            return null;
        }
        return ExtraType.valueOf(value.toUpperCase(Locale.ROOT));
    }
}
