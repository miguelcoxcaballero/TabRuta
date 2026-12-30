import com.andrerinas.openheadunit.tabruta.BlackBorderDetector;
import com.andrerinas.openheadunit.tabruta.BorderFit;

import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Prueba opcional del detector compilado con vídeo H.264 y H.265 4:2:0 y FFmpeg. Ver PRUEBAS.md. */
class ProbarBordes {
    static final int[] EDGES = {0, 1, 2, 3, 4, 5, 6, 7, 8, 11};

    // La variante con márgenes deja un área 16:10 dentro del vídeo 16:9.
    record Video(int w, int h, int crf, int margin, int fps, boolean hevc) {
        String format() { return hevc ? "hevc" : "h264"; }
        int visibleWidth() { return w - 2 * margin; }

        void draw(byte[] data, int edge, int style, int step) {
            int radius = h / 16;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int dx = Math.min(x, w - 1 - x) - edge - margin;
                int dy = Math.min(y, h - 1 - y) - edge;
                int cx = Math.max(0, radius - dx), cy = Math.max(0, radius - dy);
                int rgb = 0;
                if (dx >= 0 && dy >= 0 && cx * cx + cy * cy <= radius * radius) {
                    rgb = switch (style) {
                        case 0 -> 0xe3e5e7;
                        case 1 -> 0x202124;
                        case 2 -> y > h - 86 || x > w * .85 ? 0 : 0x354050;
                        default -> y > h - 86 || y < 48 ? 0 : 0x222427;
                    };
                    if (rgb != 0 && dx > 20 && dy > 18 && (x + 2 * y + step * 7) % 137 < 9)
                        rgb = 0x88abbd;
                }
                int i = 3 * (x + y * w);
                data[i] = (byte) (rgb >> 16);
                data[i + 1] = (byte) (rgb >> 8);
                data[i + 2] = (byte) rgb;
            }
        }

        BorderFit late(byte[] data) {
            var area = new BlackBorderDetector.Area(margin, 0, visibleWidth(), h);
            BorderFit candidate = BlackBorderDetector.INSTANCE.detect(area, false, true, null, (x, y) -> {
                int i = (margin + x + y * w) * 3;
                return ((data[i] & 255) << 16) | ((data[i + 1] & 255) << 8) | (data[i + 2] & 255);
            });
            return candidate == null ? null : candidate.common();
        }

        BorderFit read(byte[] data) {
            return BlackBorderDetector.INSTANCE.measure(w, h, w / (float) visibleWidth(), 1f, false, (x, y) -> {
                int i = (x + y * w) * 3;
                return ((data[i] & 255) << 16) | ((data[i + 1] & 255) << 8) | (data[i + 2] & 255);
            });
        }

        void check(BorderFit fit, int edge, int style) {
            if (edge == 0 && fit == null) return;
            String message = this + " escena " + style + ", marco " + edge + " px, resultado " + fit;
            if (edge == 0 || fit == null || fit.getWidth() != visibleWidth() || fit.getHeight() != h)
                throw new AssertionError(message);
            for (int side : new int[]{fit.getLeft(), fit.getTop(), fit.getRight(), fit.getBottom()}) {
                // Un píxel conservado es preferible a recortar un botón.
                if (side > edge || side < edge - 1) throw new AssertionError(message);
            }
            BorderFit measured = fit.common().onScreen(2560, 1600);
            fit = measured.withSafetyMargin();
            if (fit.getLeft() != fit.getRight() || fit.getLeft() != fit.getTop() ||
                fit.getLeft() != fit.getBottom() || fit.getLeft() < 0 ||
                (fit.getLeft() >= measured.getLeft() && measured.getLeft() > 0) ||
                (edge >= 3 && fit.getLeft() == 0))
                throw new AssertionError("Margen irregular o inseguro en " + message);
            for (int i = 0; i <= 24; i++) {
                float x = 2560f * i / 24, y = 1600f * i / 24;
                float expectedX = (2560f * fit.getLeft() + x * (2560 - fit.getLeft() - fit.getRight())) / 2560;
                float expectedY = (1600f * fit.getTop() + y * (1600 - fit.getTop() - fit.getBottom())) / 1600;
                if (Math.abs(fit.inputX(x, 2560f, fit.offsetX(2560f)) - expectedX) > .002f ||
                    Math.abs(fit.inputY(y, 1600f, fit.offsetY(1600f)) - expectedY) > .002f)
                    throw new AssertionError("Desajuste táctil en " + message);
            }
        }

        void run(Path file) throws Exception {
            byte[] data = new byte[3 * w * h];
            var args = new ArrayList<>(List.of("-y", "-f", "rawvideo", "-pix_fmt", "rgb24",
                "-s", w + "x" + h, "-framerate", Integer.toString(fps), "-i", "-", "-pix_fmt", "yuv420p",
                "-c:v", hevc ? "libx265" : "libx264", "-preset", "veryfast", "-crf", Integer.toString(crf),
                "-tune", "zerolatency", "-threads", "1"));
            if (hevc) args.addAll(List.of("-x265-params", "log-level=error:pools=none:frame-threads=1"));
            args.addAll(List.of("-f", format(), file.toString()));
            Process encoder = ffmpeg(args.toArray(String[]::new));
            try (var out = encoder.getOutputStream()) {
                for (int style = 0; style < 4; style++) for (int edge : EDGES) {
                    for (int step = 0; step < 3; step++) {
                        draw(data, edge, style, step);
                        out.write(data);
                    }
                }
            }
            if (encoder.waitFor() != 0) throw new IOException("Falló el codificador de vídeo");
            Process decoder = ffmpeg("-f", format(), "-i", file.toString(), "-pix_fmt", "rgb24",
                "-f", "rawvideo", "-threads", "1", "-");
            try (var input = decoder.getInputStream()) {
                for (int style = 0; style < 4; style++) for (int edge : EDGES) {
                    if (input.readNBytes(data, 0, data.length) != data.length) throw new EOFException();
                    BorderFit first = read(data);
                    BorderFit start = late(data);
                    if (input.readNBytes(data, 0, data.length) != data.length) throw new EOFException();
                    BorderFit second = read(data);
                    check(first == null || second == null ? null : first.common().confirmedBy(second.common()), edge, style);
                    BorderFit next = late(data);
                    BorderFit shared = start == null || next == null ? null : start.confirmedBy(next);
                    if (input.readNBytes(data, 0, data.length) != data.length) throw new EOFException();
                    BorderFit end = late(data);
                    check(shared == null || end == null ? null : shared.confirmedBy(end), edge, style);
                }
                if (input.read() != -1 || decoder.waitFor() != 0) throw new IOException("Salida de vídeo inesperada");
            } finally {
                if (decoder.isAlive()) decoder.destroy();
            }
            System.out.println(this + " · 40 casos correctos");
        }
    }

    static Process ffmpeg(String... options) throws IOException {
        List<String> cmd = new ArrayList<>(List.of("ffmpeg", "-v", "error", "-nostdin", "-filter_threads", "1", "-threads", "1"));
        cmd.addAll(Arrays.asList(options));
        return new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    }

    /** Un detalle corto puede caer entre dos de las 160 muestras del tramo recto. */
    static void checkSmallControls() {
        int cases = 0;
        for (int h : new int[]{720, 1080, 1440}) {
            int w = h * 8 / 5, edge = h / 120, first = edge - 3;
            var area = new BlackBorderDetector.Area(0, 0, w, h);
            for (int length : new int[]{4, 8, 12, 16, 24, 32, 48, 64, 80}) {
                for (int step = 1; step <= 17; step++) {
                    for (int side : new int[]{0, 1, 2, 3}) {
                        int x0 = side < 2 ? first : step * (w - length) / 18;
                        int y0 = side < 2 ? step * (h - length) / 18 : first;
                        int endX = side < 2 ? edge : x0 + length;
                        int endY = side < 2 ? y0 + length : edge;
                        var fit = BlackBorderDetector.INSTANCE.detect(area, false, true, null, (x, y) -> {
                            int u = side == 1 ? w - 1 - x : x;
                            int v = side == 3 ? h - 1 - y : y;
                            if (u >= x0 && u < endX && v >= y0 && v < endY) return 0x37383a;
                            return Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y)) < edge ? 0 : 0xcccccc;
                        });
                        int trim = fit == null ? 0 : fit.common().onScreen(2560, 1600).withSafetyMargin().getLeft();
                        if (trim <= 0 || trim >= first * 1600 / h)
                            throw new AssertionError("Detalle de " + length + " px en " + w + " × " + h +
                                ", lado " + side + ", posición " + step + ", recorte " + trim);
                        cases++;
                    }
                }
            }
        }
        System.out.println("Controles pequeños · " + cases + " posiciones con zoom y sin recorte de contenido");
    }

    public static void main(String[] args) throws Exception {
        checkSmallControls();
        Path file = Files.createTempFile("tabruta-bordes-", ".video");
        try {
            for (int w : new int[]{1280, 1920, 800}) {
                int h = w == 800 ? 480 : w * 9 / 16;
                for (int crf : new int[]{20, 26, 30}) new Video(w, h, crf, 0, 30, false).run(file);
                if (w != 800) {
                    new Video(w, h, 26, w / 20, 30, false).run(file);
                    new Video(w, h, 26, 0, 60, false).run(file);
                    new Video(w, h, 26, w / 20, 60, false).run(file);
                }
            }
            for (int margin : new int[]{0, 128}) new Video(2560, 1440, 26, margin, 60, true).run(file);
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
