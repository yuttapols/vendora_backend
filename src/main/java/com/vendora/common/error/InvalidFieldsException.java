package com.vendora.common.error;

import java.util.List;

// For rules across several fields that bean validation cannot express. Same response as bean validation.
public class InvalidFieldsException extends RuntimeException {

    public record InvalidField(String field, String code, String messageKey) {

        public static InvalidField required(String field) {
            return new InvalidField(field, "NotNull", "validation.required");
        }
    }

    private final transient List<InvalidField> fields;

    public InvalidFieldsException(List<InvalidField> fields) {
        super("Invalid fields");
        this.fields = List.copyOf(fields);
    }

    public static void throwIfAny(List<InvalidField> fields) {
        if (!fields.isEmpty()) {
            throw new InvalidFieldsException(fields);
        }
    }

    public List<InvalidField> fields() {
        return fields;
    }
}
