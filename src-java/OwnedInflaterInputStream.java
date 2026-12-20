package zlib_tiny;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * An InflaterInputStream that owns the Inflater it was given.
 * <p>
 * The JDK only releases an Inflater on close() when the stream created it
 * itself. A caller-supplied Inflater (needed for raw "nowrap" data) keeps its
 * native memory until it is garbage collected. This stream ends it on close().
 */
public final class OwnedInflaterInputStream extends InflaterInputStream {

    public OwnedInflaterInputStream(InputStream in, Inflater inflater) {
        super(in, inflater);
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            inf.end();
        }
    }
}
