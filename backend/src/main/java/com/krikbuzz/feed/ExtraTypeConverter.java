package com.krikbuzz.feed;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Stores extra types as lowercase to match the DB check constraint.
 */
@Converter(autoApply = true)
public class ExtraTypeConverter implements AttributeConverter<ExtraType, String> {

    @Override
    public String convertToDatabaseColumn(ExtraType extraType) {
        return extraType == null ? null : extraType.value();
    }

    @Override
    public ExtraType convertToEntityAttribute(String value) {
        return ExtraType.fromValue(value);
    }
}
