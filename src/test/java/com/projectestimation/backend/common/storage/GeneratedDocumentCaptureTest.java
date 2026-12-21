package com.projectestimation.backend.common.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;

class GeneratedDocumentCaptureTest {
    @TempDir
    Path tempDirectory;

    @AfterEach
    void clearCapture() {
        GeneratedDocumentCapture.clear();
    }

    @Test
    void generatedDocumentIsReturnedFromMemoryWithoutCreatingServerFiles() throws Exception {
        OpportunityRepository repository = Mockito.mock(OpportunityRepository.class);
        Opportunity opportunity = new Opportunity();
        opportunity.setId(41L);
        opportunity.setProjectFolderPath(tempDirectory.resolve("opportunity-41").toString());
        when(repository.findById(41L)).thenReturn(Optional.of(opportunity));
        OpportunityDocumentStorageService storage =
                new OpportunityDocumentStorageService(repository, tempDirectory.toString());

        byte[] generated = new byte[] { 10, 20, 30, 40 };
        GeneratedDocumentCapture.begin();
        Path returnedPath = storage.saveFile(41L, "Quality/RTM", "RTM.xls", generated);

        assertFalse(Files.exists(returnedPath));
        assertFalse(Files.exists(tempDirectory.resolve("opportunity-41")));
        assertArrayEquals(generated, storage.readFile(41L, "Quality/RTM/RTM.xls"));
        assertTrue(storage.exists(41L, "Quality/RTM/RTM.xls"));
        assertNotNull(storage.getFileChecksum(41L, "Quality/RTM/RTM.xls"));
        assertNotNull(storage.getLastModified(41L, "Quality/RTM/RTM.xls"));
        assertTrue(GeneratedDocumentCapture.payloads().stream()
                .anyMatch(document -> document.fileName().equals("RTM.xls")
                        && document.relativeFolder().equals("Quality/RTM")));
    }
}
