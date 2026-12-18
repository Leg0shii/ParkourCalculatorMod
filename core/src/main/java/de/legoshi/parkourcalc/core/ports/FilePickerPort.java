package de.legoshi.parkourcalc.core.ports;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Open-file picker for the Import .json flow. Blocks until pick or cancel. */
public interface FilePickerPort {

    /** Returns the picked path, or null on cancel / failure. Filter: *.json. */
    Path pickJsonFile();

    default CompletableFuture<Path> pickJsonFileAsync() {
        return CompletableFuture.completedFuture(pickJsonFile());
    }
}
