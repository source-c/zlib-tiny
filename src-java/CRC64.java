package zlib_tiny;

import java.util.zip.Checksum;

/**
 * CRC-64/XZ checksum (ECMA-182 polynomial, reflected, init and xorout of -1).
 * <p>
 * Whole 8-byte blocks are processed with the slicing-by-8 technique: eight
 * table lookups per block with no dependency between them, instead of eight
 * chained lookups. Pure Java, no platform requirements.
 */
public class CRC64 implements Checksum {

    private static final long poly = 0xC96C5795D7870F42L;

    private static final long[] T0 = new long[256];
    private static final long[] T1 = new long[256];
    private static final long[] T2 = new long[256];
    private static final long[] T3 = new long[256];
    private static final long[] T4 = new long[256];
    private static final long[] T5 = new long[256];
    private static final long[] T6 = new long[256];
    private static final long[] T7 = new long[256];

    private long crc = -1;

    static {
        long[][] tables = {T0, T1, T2, T3, T4, T5, T6, T7};
        for (int b = 0; b < 256; ++b) {
            long r = b;
            for (int i = 0; i < 8; ++i) {
                if ((r & 1) == 1)
                    r = (r >>> 1) ^ poly;
                else
                    r >>>= 1;
            }
            T0[b] = r;
        }
        // tables[k][b] is the CRC of byte b followed by k zero bytes
        for (int b = 0; b < 256; ++b) {
            long r = T0[b];
            for (int k = 1; k < 8; ++k) {
                r = T0[(int) r & 0xFF] ^ (r >>> 8);
                tables[k][b] = r;
            }
        }
    }

    public CRC64() {
    }

    public void update(byte b) {
        crc = T0[(b ^ (int) crc) & 0xFF] ^ (crc >>> 8);
    }

    @Override
    public void update(int b) {
        crc = T0[(b ^ (int) crc) & 0xFF] ^ (crc >>> 8);
    }

    @Override
    public void update(byte[] buf) {
        update(buf, 0, buf.length);
    }

    @Override
    public void update(byte[] buf, int off, int len) {
        int end = off + len;
        long c = crc;

        // Slicing-by-8: fold 8 input bytes into the CRC, then look all 8 up at once
        while (end - off >= 8) {
            c ^= (buf[off] & 0xFFL)
                    | (buf[off + 1] & 0xFFL) << 8
                    | (buf[off + 2] & 0xFFL) << 16
                    | (buf[off + 3] & 0xFFL) << 24
                    | (buf[off + 4] & 0xFFL) << 32
                    | (buf[off + 5] & 0xFFL) << 40
                    | (buf[off + 6] & 0xFFL) << 48
                    | (buf[off + 7] & 0xFFL) << 56;
            c = T7[(int) c & 0xFF]
                    ^ T6[(int) (c >>> 8) & 0xFF]
                    ^ T5[(int) (c >>> 16) & 0xFF]
                    ^ T4[(int) (c >>> 24) & 0xFF]
                    ^ T3[(int) (c >>> 32) & 0xFF]
                    ^ T2[(int) (c >>> 40) & 0xFF]
                    ^ T1[(int) (c >>> 48) & 0xFF]
                    ^ T0[(int) (c >>> 56)];
            off += 8;
        }

        // Remaining bytes
        while (off < end) {
            c = T0[(buf[off++] ^ (int) c) & 0xFF] ^ (c >>> 8);
        }

        crc = c;
    }

    @Override
    public long getValue() {
        return ~crc;
    }

    @Override
    public void reset() {
        crc = -1;
    }
}
