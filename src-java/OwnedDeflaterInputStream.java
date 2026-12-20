package zlib_tiny;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.Deflater;
import java.util.zip.DeflaterInputStream;

/**
 * A DeflaterInputStream that owns the Deflater it was given.
 * <p>
 * The JDK only releases a Deflater on close() when the stream created it
 * itself. A caller-supplied Deflater (needed to set a compression level) keeps
 * its native memory until it is garbage collected. This stream ends it on
 * close().
 */
public final class OwnedDeflaterInputStream extends DeflaterInputStream {

    public OwnedDeflaterInputStream(InputStream in, Deflater deflater) {
        super(in, deflater);
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            def.end();
        }
    }
}
