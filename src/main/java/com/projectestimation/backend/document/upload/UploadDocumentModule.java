package com.projectestimation.backend.document.upload;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Supported opportunity document modules, their physical storage folders
 * (relative to the opportunity's projectFolderPath), and their database
 * multiplicity rules verified against the JPA entity/repository architecture.
 */
public enum UploadDocumentModule {

    SRS("SRS", "Baseline/SRS", Multiplicity.SINGLE, "SRS",
            Set.of("docx", "pdf", "txt", "md")),
    SDD("SDD", "Baseline/SDD", Multiplicity.SINGLE, "SDD",
            Set.of("docx", "pdf", "txt", "md")),
    PMP("PMP", "Baseline/PMP", Multiplicity.SINGLE, "PMP",
            Set.of("docx", "pdf", "txt", "md")),
    PROJECT_SCHEDULE("Project Schedule", "Baseline/PMP", Multiplicity.SINGLE, "PROJECT_SCHEDULE",
            Set.of("xlsx", "xls", "csv")),
    TEAM_ORGANIZATION("Team Organization", "Baseline/PMP", Multiplicity.SINGLE, "PROJECT_TEAM_ORGANIZATION",
            Set.of("xlsx", "xls", "csv")),
    ESTIMATION("Estimation", "Baseline/Estimation", Multiplicity.SINGLE, "ESTIMATION",
            Set.of("xlsx", "xls", "csv")),
    RTM("RTM", "Quality/RTM", Multiplicity.SINGLE, "RTM",
            Set.of("xlsx", "xls", "csv")),
    TEST_CASES("Test Cases", "Quality/Test/Test Case", Multiplicity.SINGLE, "TEST_CASES",
            Set.of("xlsx", "xls", "csv")),
    DAR("DAR", "Quality/DAR", Multiplicity.SINGLE, "DAR",
            Set.of("docx", "pdf", "txt", "md")),
    PROJECT_METRICS("Project Metrics", "Quality", Multiplicity.SINGLE, "PROJECT_METRICS",
            Set.of("xlsx", "xls", "csv")),
    REVIEW("Review", "Quality/Review", Multiplicity.SINGLE, "REVIEW",
            Set.of("docx", "pdf", "xlsx", "xls", "csv", "txt", "md")),

    MOM("MOM", "Quality/MOM", Multiplicity.MULTIPLE, "MOM",
            Set.of("docx", "pdf", "txt", "md")),
    PSR("PSR", "Quality/PSR", Multiplicity.MULTIPLE, "PSR",
            Set.of("docx", "pdf", "txt", "md")),
    QPM("QPM", "Quality/QPM", Multiplicity.MULTIPLE, "QPM",
            Set.of("xlsx", "xls", "csv", "docx", "pdf")),
    CAR("CAR", "Quality/CAR", Multiplicity.MULTIPLE, "CAR",
            Set.of("xlsx", "xls", "csv", "docx", "pdf")),
    PROPOSAL("Proposal", "proposal-v", Multiplicity.MULTIPLE, "PROPOSAL",
            Set.of("docx", "pdf", "md", "txt"));

    public enum Multiplicity {
        SINGLE,
        MULTIPLE
    }

    public static final Set<String> ALL_SUPPORTED_EXTENSIONS = Set.of(
            "docx", "pdf", "xlsx", "xls", "csv", "txt", "md"
    );

    private final String displayName;
    private final String relativeFolder;
    private final Multiplicity multiplicity;
    private final String syncEventType;
    private final Set<String> allowedExtensions;

    UploadDocumentModule(
            String displayName,
            String relativeFolder,
            Multiplicity multiplicity,
            String syncEventType,
            Set<String> allowedExtensions) {
        this.displayName = displayName;
        this.relativeFolder = relativeFolder;
        this.multiplicity = multiplicity;
        this.syncEventType = syncEventType;
        this.allowedExtensions = allowedExtensions;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getRelativeFolder() {
        return relativeFolder;
    }

    public Multiplicity getMultiplicity() {
        return multiplicity;
    }

    public boolean isSingleDocument() {
        return multiplicity == Multiplicity.SINGLE;
    }

    public String getSyncEventType() {
        return syncEventType;
    }

    public Set<String> getAllowedExtensions() {
        return allowedExtensions;
    }

    public String getBehaviorDescription() {
        if (isSingleDocument()) {
            return "Uploading this document will replace the existing document reference. The previous document will be preserved in version history.";
        }
        return "Uploading this document will add a new document. Existing documents will be retained.";
    }

    public static UploadDocumentModule fromInput(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Document module is required.");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        return Arrays.stream(values())
                .filter(m -> m.name().equals(normalized) || m.displayName.equalsIgnoreCase(raw.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported document module: " + raw));
    }
}

