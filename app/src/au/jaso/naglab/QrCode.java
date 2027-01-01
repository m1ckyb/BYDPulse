package au.jaso.naglab;

import java.nio.charset.StandardCharsets;

/**
 * Minimal, zero-dependency pure-Java QR Code encoder (ISO/IEC 18004, Byte mode, ECC Level L,
 * Versions 1..4 — up to 78 UTF-8 bytes) for rendering dynamic LAN URLs (e.g. Wi-Fi Backup
 * http://192.168.x.x:8765) as scannable QR codes on the car screen.
 *
 * Pure Java (no Android imports), unit-tested by QrCodeTest.
 */
final class QrCode {
    // Version 1..4 ECC-L specs: {dataCodewords, ecCodewords, alignmentCenter (0 if none)}
    private static final int[][] SPEC = {
            null,
            {19, 7, 0},   // V1: 21x21, max 17 bytes
            {34, 10, 18}, // V2: 25x25, max 32 bytes
            {55, 15, 22}, // V3: 29x29, max 53 bytes
            {80, 20, 26}, // V4: 33x33, max 78 bytes
    };

    // Precomputed 15-bit format info for ECC Level L (01) and masks 0..7 (with BCH + 0x5412 mask)
    private static final int[] FORMAT_L = {
            0x77C4, 0x72F3, 0x7DAA, 0x789D, 0x662F, 0x6318, 0x6C41, 0x6976
    };

    final int size;
    final boolean[][] dark;

    private QrCode(int size, boolean[][] dark) {
        this.size = size;
        this.dark = dark;
    }

    /** Encodes a short UTF-8 string (<= 78 bytes) into a QR matrix, or null if too long/empty. */
    static QrCode encode(String text) {
        if (text == null || text.isEmpty()) return null;
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        int ver = 0;
        for (int v = 1; v <= 4; v++) {
            if (bytes.length + 2 <= SPEC[v][0]) {
                ver = v;
                break;
            }
        }
        if (ver == 0) return null;

        int dataCw = SPEC[ver][0];
        int ecCw = SPEC[ver][1];
        int align = SPEC[ver][2];
        int n = 17 + 4 * ver;

        // 1. Build data bit stream: Mode 0100 (Byte), 8-bit length, payload, terminator, pad bytes
        byte[] data = new byte[dataCw];
        int bitPos = 0;
        bitPos = putBits(data, bitPos, 0x4, 4);
        bitPos = putBits(data, bitPos, bytes.length, 8);
        for (byte b : bytes) bitPos = putBits(data, bitPos, b & 0xFF, 8);
        int capBits = dataCw * 8;
        int term = Math.min(4, capBits - bitPos);
        bitPos = putBits(data, bitPos, 0, term);
        if ((bitPos & 7) != 0) bitPos += 8 - (bitPos & 7);
        int byteIdx = bitPos / 8;
        boolean alt = true;
        while (byteIdx < dataCw) {
            data[byteIdx++] = (byte) (alt ? 0xEC : 0x11);
            alt = !alt;
        }

        // 2. Append Reed-Solomon ECC codewords (single block for V1..V4 ECC-L)
        byte[] ec = rsCompute(data, ecCw);
        byte[] all = new byte[dataCw + ecCw];
        System.arraycopy(data, 0, all, 0, dataCw);
        System.arraycopy(ec, 0, all, dataCw, ecCw);

        // 3. Place function patterns
        boolean[][] mod = new boolean[n][n];
        boolean[][] fn = new boolean[n][n];
        drawFinder(mod, fn, 0, 0);
        drawFinder(mod, fn, n - 7, 0);
        drawFinder(mod, fn, 0, n - 7);
        if (align > 0) drawAlignment(mod, fn, align, align);
        for (int i = 8; i < n - 8; i++) {
            boolean d = (i % 2 == 0);
            mod[6][i] = d; fn[6][i] = true;
            mod[i][6] = d; fn[i][6] = true;
        }
        mod[n - 8][8] = true; fn[n - 8][8] = true; // dark module
        reserveFormat(fn, n);

        // 4. Zig-zag place codewords
        int bi = 0, totalBits = all.length * 8;
        boolean up = true;
        for (int right = n - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int step = 0; step < n; step++) {
                int y = up ? (n - 1 - step) : step;
                for (int dx = 0; dx < 2; dx++) {
                    int x = right - dx;
                    if (!fn[y][x]) {
                        boolean bit = bi < totalBits && (((all[bi >>> 3] >>> (7 - (bi & 7))) & 1) != 0);
                        mod[y][x] = bit;
                        bi++;
                    }
                }
            }
            up = !up;
        }

        // 5. Pick best mask (0..7) by penalty score
        int bestMask = 0, bestPen = Integer.MAX_VALUE;
        boolean[][] best = null;
        for (int m = 0; m < 8; m++) {
            boolean[][] cand = applyMask(mod, fn, n, m);
            writeFormat(cand, n, FORMAT_L[m]);
            int pen = penalty(cand, n);
            if (pen < bestPen) {
                bestPen = pen;
                bestMask = m;
                best = cand;
            }
        }
        return new QrCode(n, best);
    }

    private static int putBits(byte[] out, int bitPos, int val, int len) {
        for (int i = len - 1; i >= 0; i--) {
            if (((val >>> i) & 1) != 0) {
                out[bitPos >>> 3] |= (byte) (1 << (7 - (bitPos & 7)));
            }
            bitPos++;
        }
        return bitPos;
    }

    private static void drawFinder(boolean[][] mod, boolean[][] fn, int ox, int oy) {
        int n = mod.length;
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int x = ox + dx, y = oy + dy;
                if (x < 0 || y < 0 || x >= n || y >= n) continue;
                int dist = Math.max(Math.abs(dx - 3), Math.abs(dy - 3));
                mod[y][x] = (dist != 2 && dist != 4);
                fn[y][x] = true;
            }
        }
    }

    private static void drawAlignment(boolean[][] mod, boolean[][] fn, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                mod[cy + dy][cx + dx] = (dist != 1);
                fn[cy + dy][cx + dx] = true;
            }
        }
    }

    private static void reserveFormat(boolean[][] fn, int n) {
        for (int i = 0; i <= 8; i++) {
            fn[8][i] = true;
            fn[i][8] = true;
        }
        for (int i = n - 8; i < n; i++) {
            fn[8][i] = true;
            fn[i][8] = true;
        }
    }

    private static void writeFormat(boolean[][] m, int n, int bits) {
        // Bit 14 = MSB, Bit 0 = LSB
        for (int i = 0; i <= 5; i++) m[8][i] = ((bits >>> (14 - i)) & 1) != 0;
        m[8][7] = ((bits >>> 8) & 1) != 0;
        m[8][8] = ((bits >>> 7) & 1) != 0;
        m[7][8] = ((bits >>> 6) & 1) != 0;
        for (int i = 0; i <= 5; i++) m[5 - i][8] = ((bits >>> (5 - i)) & 1) != 0;

        for (int i = 0; i < 8; i++) m[8][n - 1 - i] = ((bits >>> i) & 1) != 0;
        for (int i = 0; i < 7; i++) m[n - 7 + i][8] = ((bits >>> (14 - i)) & 1) != 0;
    }

    private static boolean[][] applyMask(boolean[][] mod, boolean[][] fn, int n, int mask) {
        boolean[][] out = new boolean[n][n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                boolean flip = false;
                if (!fn[y][x]) {
                    switch (mask) {
                        case 0: flip = ((y + x) % 2) == 0; break;
                        case 1: flip = (y % 2) == 0; break;
                        case 2: flip = (x % 3) == 0; break;
                        case 3: flip = ((y + x) % 3) == 0; break;
                        case 4: flip = (((y / 2) + (x / 3)) % 2) == 0; break;
                        case 5: flip = (((y * x) % 2) + ((y * x) % 3)) == 0; break;
                        case 6: flip = ((((y * x) % 2) + ((y * x) % 3)) % 2) == 0; break;
                        case 7: flip = ((((y + x) % 2) + ((y * x) % 3)) % 2) == 0; break;
                    }
                }
                out[y][x] = mod[y][x] ^ flip;
            }
        }
        return out;
    }

    private static int penalty(boolean[][] m, int n) {
        int pen = 0;
        for (int y = 0; y < n; y++) {
            int run = 1;
            for (int x = 1; x < n; x++) {
                if (m[y][x] == m[y][x - 1]) {
                    if (++run == 5) pen += 3;
                    else if (run > 5) pen++;
                } else run = 1;
            }
        }
        for (int x = 0; x < n; x++) {
            int run = 1;
            for (int y = 1; y < n; y++) {
                if (m[y][x] == m[y - 1][x]) {
                    if (++run == 5) pen += 3;
                    else if (run > 5) pen++;
                } else run = 1;
            }
        }
        int darkCount = 0;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (m[y][x]) darkCount++;
                if (y + 1 < n && x + 1 < n && m[y][x] == m[y][x + 1]
                        && m[y][x] == m[y + 1][x] && m[y][x] == m[y + 1][x + 1]) {
                    pen += 3;
                }
            }
        }
        int pct = (darkCount * 100) / (n * n);
        pen += (Math.abs(pct - 50) / 5) * 10;
        return pen;
    }

    // GF(256) Reed-Solomon with primitive polynomial 0x11D
    private static int gfMul(int a, int b) {
        int r = 0;
        for (int i = 0; i < 8; i++) {
            if ((b & 1) != 0) r ^= a;
            boolean hi = (a & 0x80) != 0;
            a = (a << 1) & 0xFF;
            if (hi) a ^= 0x1D;
            b >>>= 1;
        }
        return r;
    }

    private static byte[] rsCompute(byte[] data, int ecLen) {
        int[] gen = new int[ecLen + 1];
        gen[0] = 1;
        int root = 1;
        for (int i = 0; i < ecLen; i++) {
            for (int j = i + 1; j >= 1; j--) {
                gen[j] = gen[j - 1] ^ gfMul(gen[j], root);
            }
            gen[0] = gfMul(gen[0], root);
            root = gfMul(root, 2);
        }
        int[] rem = new int[ecLen];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            for (int j = 0; j < ecLen; j++) {
                rem[j] ^= gfMul(gen[ecLen - 1 - j], factor);
            }
        }
        byte[] out = new byte[ecLen];
        for (int i = 0; i < ecLen; i++) out[i] = (byte) rem[i];
        return out;
    }
}
