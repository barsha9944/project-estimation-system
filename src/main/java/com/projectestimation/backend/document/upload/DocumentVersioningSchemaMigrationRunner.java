package com.projectestimation.backend.document.upload;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Non-destructively drops legacy single-row UNIQUE constraints on opportunity_id
 * across single-document and review tables so INACTIVE historical records can
 * coexist with a single ACTIVE record, and backfills record_status/version_number.
 * Fails fast on PostgreSQL if a required schema migration step cannot be completed.
 */
@Component
public class DocumentVersioningSchemaMigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DocumentVersioningSchemaMigrationRunner.class);

    private static final List<String> SINGLE_OPP_UNIQUE_TABLES = List.of(
            "software_requirements_specifications",
            "sdd",
            "project_management_plans",
            "requirements_traceability_matrices",
            "decision_analysis_resolution",
            "project_metrics",
            "estimation_analysis",
            "project_team_organizations",
            "pmp_reviews",
            "dar_reviews"
    );

    private static final List<String> VERSIONED_TABLES = List.of(
            "software_requirements_specifications",
            "sdd",
            "project_management_plans",
            "requirements_traceability_matrices",
            "decision_analysis_resolution",
            "project_schedule",
            "project_metrics",
            "estimation_analysis",
            "project_team_organizations",
            "test_cases",
            "document_reviews",
            "pmp_reviews",
            "pmp_review_documents",
            "dar_reviews"
    );

    private final DataSource dataSource;

    public DocumentVersioningSchemaMigrationRunner(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection conn = dataSource.getConnection()) {
            String productName = conn.getMetaData().getDatabaseProductName();
            if (productName == null || !productName.toLowerCase().contains("postgresql")) {
                log.info("Skipping PostgreSQL-specific constraint migration on database '{}'", productName);
                return;
            }

            int droppedCount = 0;
            for (String table : SINGLE_OPP_UNIQUE_TABLES) {
                if (tableExists(conn, table)) {
                    droppedCount += dropSingleOpportunityUniqueConstraints(conn, table);
                }
            }
            if (tableExists(conn, "document_reviews")) {
                droppedCount += dropCompositeUniqueConstraints(conn, "document_reviews");
            }

            int backfilledRows = 0;
            for (String table : VERSIONED_TABLES) {
                if (tableExists(conn, table)) {
                    backfilledRows += backfillVersioningColumns(conn, table);
                }
            }
            if (tableExists(conn, "document_reviews")) {
                ensureIntegerColumn(conn, "document_reviews", "document_version");
            }

            log.info("Document versioning schema migration verified on PostgreSQL (constraintsDropped={}, rowsBackfilled={})",
                    droppedCount, backfilledRows);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Document versioning schema migration failed: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Document versioning schema migration failed: " + ex.getMessage(), ex);
        }
    }

    private boolean tableExists(Connection conn, String tableName) throws SQLException {
        String sql = "SELECT 1 FROM information_schema.tables WHERE table_schema = current_schema() AND table_name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private boolean columnExists(Connection conn, String tableName, String columnName) throws SQLException {
        String sql = "SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = ? AND column_name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setString(2, columnName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private int dropSingleOpportunityUniqueConstraints(Connection conn, String tableName) throws SQLException {
        String sql = """
                SELECT c.conname
                FROM pg_constraint c
                JOIN pg_class t ON c.conrelid = t.oid
                JOIN pg_namespace n ON t.relnamespace = n.oid
                JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY(c.conkey)
                WHERE n.nspname = current_schema()
                  AND t.relname = ?
                  AND c.contype = 'u'
                  AND array_length(c.conkey, 1) = 1
                  AND a.attname = 'opportunity_id'
                """;
        int dropped = 0;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String constraintName = rs.getString("conname");
                    dropConstraint(conn, tableName, constraintName);
                    dropped++;
                }
            }
        }
        return dropped;
    }

    private int dropCompositeUniqueConstraints(Connection conn, String tableName) throws SQLException {
        String sql = """
                SELECT c.conname
                FROM pg_constraint c
                JOIN pg_class t ON c.conrelid = t.oid
                JOIN pg_namespace n ON t.relnamespace = n.oid
                WHERE n.nspname = current_schema()
                  AND t.relname = ?
                  AND c.contype = 'u'
                """;
        int dropped = 0;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String constraintName = rs.getString("conname");
                    dropConstraint(conn, tableName, constraintName);
                    dropped++;
                }
            }
        }
        return dropped;
    }

    private void dropConstraint(Connection conn, String tableName, String constraintName) throws SQLException {
        if (constraintName == null || !constraintName.matches("[A-Za-z0-9_]+")
                || !tableName.matches("[A-Za-z0-9_]+")) {
            throw new IllegalStateException("Unsafe identifier in schema migration: " + tableName + "." + constraintName);
        }
        try (Statement st = conn.createStatement()) {
            st.execute("ALTER TABLE " + tableName + " DROP CONSTRAINT IF EXISTS " + constraintName);
            log.info("Dropped legacy unique constraint '{}' on {}", constraintName, tableName);
        }
    }

    private int backfillVersioningColumns(Connection conn, String tableName) throws SQLException {
        if (!tableName.matches("[A-Za-z0-9_]+")) {
            throw new IllegalStateException("Unsafe table name in schema migration: " + tableName);
        }
        int updated = 0;
        try (Statement st = conn.createStatement()) {
            if (columnExists(conn, tableName, "record_status")) {
                updated += st.executeUpdate("UPDATE " + tableName + " SET record_status = 'ACTIVE' WHERE record_status IS NULL");
            }
            if (columnExists(conn, tableName, "version_number")) {
                updated += st.executeUpdate("UPDATE " + tableName + " SET version_number = 1 WHERE version_number IS NULL");
            }
        }
        return updated;
    }

    private void ensureIntegerColumn(Connection conn, String tableName, String columnName) throws SQLException {
        String sql = "SELECT data_type FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = ? AND column_name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setString(2, columnName);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String dataType = rs.getString("data_type");
                    if (dataType != null && dataType.toLowerCase().contains("char")) {
                        try (Statement st = conn.createStatement()) {
                            st.execute("ALTER TABLE " + tableName + " ALTER COLUMN " + columnName
                                    + " TYPE integer USING NULLIF(regexp_replace(" + columnName + ", '[^0-9]', '', 'g'), '')::integer");
                            log.info("Converted {}.{} from {} to integer", tableName, columnName, dataType);
                        }
                    }
                }
            }
        }
    }
}
