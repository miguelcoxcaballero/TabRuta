import com.andrerinas.openheadunit.tabruta.BlackBorderDetector;
import com.andrerinas.openheadunit.tabruta.BorderFit;

import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Prueba opcional del detector compilado con vídeo H.264 4:2:0 y FFmpeg. Ver PRUEBAS.md. */
class ProbarBordes {
    static final int[] EDGES = {0, 1, 2, 3, 4, 5, 6, 7, 8, 11};

    // La variante con márgenes deja un área 16:10 dentro del vídeo 16:9.
    record Video(int w, int h, int crf, int margin) {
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
            for (int i = 0; i <= 24; i++) {
                float x = 2560f * i / 24, y = 1600f * i / 24;
                float expectedX = (2560f * fit.getLeft() + x * (visibleWidth() - fit.getLeft() - fit.getRight())) / visibleWidth();
                float expectedY = (1600f * fit.getTop() + y * (h - fit.getTop() - fit.getBottom())) / h;
                if (Math.abs(fit.inputX(x, 2560f, fit.offsetX(2560f)) - expectedX) > .002f ||
                    Math.abs(fit.inputY(y, 1600f, fit.offsetY(1600f)) - expectedY) > .002f)
                    throw new AssertionError("Desajuste táctil en " + message);
            }
        }

        void run(Path file) throws Exception {
            byte[] data = new byte[3 * w * h];
            Process encoder = ffmpeg("-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", w + "x" + h,
                "-framerate", "30", "-i", "-", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset",
                "veryfast", "-crf", Integer.toString(crf), "-tune", "zerolatency", "-threads", "1", "-f", "h264", file.toString());
            try (var out = encoder.getOutputStream()) {
                for (int style = 0; style < 4; style++) for (int edge : EDGES) {
                    for (int step = 0; step < 2; step++) {
                        draw(data, edge, style, step);
                        out.write(data);
                    }
                }
            }
            if (encoder.waitFor() != 0) throw new IOException("Falló el codificador H.264");
            Process decoder = ffmpeg("-f", "h264", "-i", file.toString(), "-pix_fmt", "rgb24",
                "-f", "rawvideo", "-threads", "1", "-");
            try (var input = decoder.getInputStream()) {
                for (int style = 0; style < 4; style++) for (int edge : EDGES) {
                    if (input.readNBytes(data, 0, data.length) != data.length) throw new EOFException();
                    BorderFit first = read(data);
                    if (input.readNBytes(data, 0, data.length) != data.length) throw new EOFException();
                    BorderFit second = read(data);
                    check(first == null || second == null ? null : first.confirmedBy(second), edge, style);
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

    public static void main(String[] args) throws Exception {
        Path file = Files.createTempFile("tabruta-bordes-", ".h264");
        try {
            for (int w : new int[]{1280, 1920, 800}) {
                int h = w == 800 ? 480 : w * 9 / 16;
                for (int crf : new int[]{20, 26, 30}) new Video(w, h, crf, 0).run(file);
                if (w != 800) new Video(w, h, 26, w / 20).run(file);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
