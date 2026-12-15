package com.projectestimation.backend.qpm.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Safely drops any legacy single-column UNIQUE constraint on qpm_documents(opportunity_id)
 * left over from the earlier @OneToOne mapping, preserving all existing QPM records.
 */
@Component
public class QpmSchemaMigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(QpmSchemaMigrationRunner.class);
    private final DataSource dataSource;

    public QpmSchemaMigrationRunner(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection conn = dataSource.getConnection()) {
            String productName = conn.getMetaData().getDatabaseProductName();
            if (productName == null || !productName.toLowerCase().contains("postgresql")) {
                return;
            }

            String findConstraintSql = """
                    SELECT c.conname
                    FROM pg_constraint c
                    JOIN pg_class t ON c.conrelid = t.oid
                    JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY(c.conkey)
                    WHERE t.relname = 'qpm_documents'
                      AND c.contype = 'u'
                      AND array_length(c.conkey, 1) = 1
                      AND a.attname = 'opportunity_id'
                    """;

            try (PreparedStatement ps = conn.prepareStatement(findConstraintSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String constraintName = rs.getString("conname");
                    if (constraintName != null && constraintName.matches("[A-Za-z0-9_]+")) {
                        try (Statement st = conn.createStatement()) {
                            st.execute("ALTER TABLE qpm_documents DROP CONSTRAINT IF EXISTS " + constraintName);
                            log.info("Dropped legacy unique constraint '{}' on qpm_documents(opportunity_id)", constraintName);
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Could not check/drop legacy unique constraint on qpm_documents: {}", ex.getMessage());
        }
    }
}
