package dev.Tributino.FinSight.validation;

import java.util.Set;

public enum SortScope {
    TRANSACTION("id", "amount", "transactionDate", "createdAt"),
    CATEGORY("id", "name", "createdAt"),
    USER("id", "name", "email", "createdAt", "role", "enabled");

    private final Set<String> fields;

    SortScope(String... fields) {
        this.fields = Set.of(fields);
    }

    public boolean allows(String field) {
        return fields.contains(field);
    }
}