package se.kommunfix.storage;

import java.io.IOException;
import java.io.InputStream;

/**
 * An open stored object: its content stream and size in bytes. Close it (the HTTP connection to
 * Garage stays open until then).
 */
public record StoredObject(InputStream content, long size) implements AutoCloseable {

    @Override
    public void close() throws IOException {
        content.close();
    }
}
