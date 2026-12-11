package com.projectestimation.backend.common.storage;

import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Service;

import com.projectestimation.backend.common.exception.BadRequestException;

/**
 * Opens a native Windows directory chooser on the Swing Event Dispatch Thread
 * so the user can pick the parent folder for a newly created project/opportunity.
 */
@Service
public class FolderSelectionService {

    private static final Logger log = LogManager.getLogger(FolderSelectionService.class);

    /**
     * Prompts the user to select an existing, writable parent directory on the local machine.
     * Returns {@link Optional#empty()} if the user cancels the dialog.
     */
    public Optional<Path> selectParentDirectory(String projectName) {
        if (GraphicsEnvironment.isHeadless()) {
            throw new BadRequestException(
                    "Interactive desktop session is required to open the Windows folder selection dialog.");
        }

        AtomicReference<Optional<Path>> selectedRef = new AtomicReference<>(Optional.empty());
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        Runnable showDialogTask = () -> {
            JFrame owner = null;
            try {
                try {
                    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                } catch (Exception lafEx) {
                    log.warn("Could not apply system LookAndFeel for folder dialog: {}", lafEx.getMessage());
                }

                owner = new JFrame();
                owner.setUndecorated(true);
                owner.setAlwaysOnTop(true);
                owner.setSize(0, 0);
                owner.setLocationRelativeTo(null);
                owner.setVisible(true);
                owner.toFront();
                owner.requestFocus();

                JFileChooser chooser = new JFileChooser();
                chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                chooser.setAcceptAllFileFilterUsed(false);
                chooser.setMultiSelectionEnabled(false);
                chooser.setDialogTitle(
                        projectName != null && !projectName.isBlank()
                                ? "Select Parent Folder for Project: " + projectName.trim()
                                : "Select Parent Folder for Project");

                int result = chooser.showOpenDialog(owner);
                if (result == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
                    selectedRef.set(Optional.of(chooser.getSelectedFile().toPath().toAbsolutePath().normalize()));
                }
            } catch (Throwable t) {
                errorRef.set(t);
            } finally {
                if (owner != null) {
                    owner.dispose();
                }
            }
        };

        try {
            if (SwingUtilities.isEventDispatchThread()) {
                showDialogTask.run();
            } else {
                SwingUtilities.invokeAndWait(showDialogTask);
            }
        } catch (Exception ex) {
            log.error("Failed to display Windows folder selection dialog", ex);
            throw new BadRequestException("Unable to open folder selection dialog.");
        }

        if (errorRef.get() != null) {
            log.error("Error inside folder selection dialog", errorRef.get());
            throw new BadRequestException("Unable to open folder selection dialog.");
        }

        Optional<Path> selected = selectedRef.get();
        selected.ifPresent(this::validateParentDirectory);
        return selected;
    }

    /**
     * Validates that a selected or supplied parent directory exists, is a directory, and is writable.
     */
    public Path validateParentDirectory(Path parentDir) {
        if (parentDir == null) {
            throw new BadRequestException("Parent directory is required.");
        }
        Path normalized = parentDir.toAbsolutePath().normalize();
        if (!Files.exists(normalized) || !Files.isDirectory(normalized)) {
            throw new BadRequestException("Selected path is not an existing directory.");
        }
        if (!Files.isWritable(normalized)) {
            throw new BadRequestException("Selected directory is not writable.");
        }
        return normalized;
    }
}
