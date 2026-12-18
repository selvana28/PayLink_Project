package com.paylnk.paylink;

import com.paylnk.paylink.domain.entity.FeeTier;
import com.paylnk.paylink.domain.entity.Notification;
import com.paylnk.paylink.domain.entity.ReconciliationItem;
import com.paylnk.paylink.domain.entity.ReconciliationRun;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Fast, DB-free guard: every column of the V5 tables must be mapped by its entity (and no extra ones),
// so a renamed column fails here instead of at the first INSERT.
class ReconciliationSchemaMappingTest {

    private static final String MIGRATION = "/db/migration/V7__create_fees_notifications_reconciliation_schema.sql";

    @Test
    void feeTierMatchesMigration() throws IOException {
        assertMatches(FeeTier.class);
    }

    @Test
    void notificationMatchesMigration() throws IOException {
        assertMatches(Notification.class);
    }

    @Test
    void reconciliationRunMatchesMigration() throws IOException {
        assertMatches(ReconciliationRun.class);
    }

    @Test
    void reconciliationItemMatchesMigration() throws IOException {
        assertMatches(ReconciliationItem.class);
    }

    private void assertMatches(Class<?> entity) throws IOException {
        String table = entity.getAnnotation(Table.class).name();
        Set<String> schemaColumns = columnsOf(readMigration(), table);
        Set<String> mappedColumns = mappedColumns(entity);

        assertTrue(!schemaColumns.isEmpty(), "table not found in migration: " + table);
        assertEquals(schemaColumns, mappedColumns, "entity " + entity.getSimpleName() + " vs table " + table);
    }

    private Set<String> mappedColumns(Class<?> entity) {
        Set<String> columns = new HashSet<>();
        for (Field field : entity.getDeclaredFields()) {
            if (field.isAnnotationPresent(Transient.class)) {
                continue;
            }
            Column column = field.getAnnotation(Column.class);
            if (column != null) {
                columns.add(column.name());
            } else if (field.isAnnotationPresent(Id.class)) {
                columns.add("id");
            }
        }
        return columns;
    }

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getResourceAsStream(MIGRATION)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        }
    }

    // Reads the first-level lines of "CREATE TABLE name ( ... );" and returns the
    // column names
    private Set<String> columnsOf(String sql, String table) {
        Matcher matcher = Pattern.compile("CREATE TABLE\\s+" + table + "\\s*\\((.*?)\\n\\);", Pattern.DOTALL)
                .matcher(sql);
        Set<String> columns = new HashSet<>();
        if (!matcher.find()) {
            return columns;
        }
        int depth = 0;
        for (String rawLine : matcher.group(1).split("\\n")) {
            String line = rawLine.trim();
            if (depth == 0 && !line.isEmpty() && !line.startsWith("CONSTRAINT") && !line.startsWith("--")) {
                columns.add(line.split("\\s+")[0]);
            }
            depth += count(line, '(') - count(line, ')');
        }
        return columns;
    }

    private int count(String text, char c) {
        int total = 0;
        for (char ch : text.toCharArray()) {
            if (ch == c) {
                total++;
            }
        }
        return total;
    }
}
