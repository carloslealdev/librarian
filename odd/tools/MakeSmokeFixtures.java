import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Generates the fixtures the T18 smoke needs: many small, genuinely valid EPUB files.
 *
 * <p>WHY A GENERATOR: the residual half of T18 asks whether the library stays smooth with 1,000+ real files (PRD
 * R26), and "smooth" cannot be judged with three books. The files must be cheap enough that 1,200 of them take
 * seconds, and correct enough that the scanner parses them like a real book.
 *
 * <p>WHY THIS IS JAVA AND NOT POWERSHELL: an EPUB is an OCF container, and the spec requires the {@code mimetype}
 * entry to be the FIRST entry AND to be STORED (uncompressed). .NET Framework's {@code ZipArchive} cannot emit a
 * STORED entry -- {@code CompressionLevel.NoCompression} still writes the Deflate METHOD, it merely does not
 * compress. The first version of this generator was a PowerShell script that claimed validity and produced a
 * deflated mimetype; {@code unzip -lv} showed it. {@code java.util.zip} honours {@code ZipEntry#setMethod(STORED)}
 * once the size and CRC are known, which is what makes the container correct.
 *
 * <p>PDFs are deliberately NOT generated: a PDF needs a byte-correct xref table to be parsed at all, and a broken
 * one would silently exercise the "corrupt file" path instead of the reading path. Drop one real PDF into the
 * folder by hand if the PDF half of the smoke needs it.
 *
 * <p>USAGE (single-file source launcher, JDK 11+, e.g. Android Studio's JBR). Run it from {@code Ereader/} so the
 * default output lands inside the ignored {@code build/} directory -- 1,200 generated files must never be committed:
 * <pre>
 *   cd Ereader
 *   "$JAVA_HOME/bin/java" ../odd/tools/MakeSmokeFixtures.java 1200 build/smoke-fixtures
 *   adb push build/smoke-fixtures/. /sdcard/Download/ereader-smoke/
 * </pre>
 * Measured on this machine: 1,200 files in about 3 seconds, 5.2 MB total.
 */
public final class MakeSmokeFixtures {

    private static final String[] WORDS = {
        "river", "mountain", "silence", "lantern", "harbour", "September", "letter", "window", "cobalt",
        "morning", "zagreb", "echo", "cartographer", "salt", "orchard", "winter", "compass", "atlas",
        "velvet", "threshold", "monsoon", "cipher", "hollow", "amber", "north", "fragment", "tide",
    };
    private static final String[] FIRST = {
        "Ada", "Bruno", "Carla", "Dmitri", "Elena", "Farid", "Greta", "Hugo", "Iris", "Jonas",
    };
    private static final String[] LAST = {
        "Marchetti", "OShea", "Kovacs", "Lindqvist", "Nakamura", "Pereyra", "Quintero", "Ravel",
    };

    public static void main(String[] args) throws IOException {
        int count = args.length > 0 ? Integer.parseInt(args[0]) : 1200;
        Path outDir = Path.of(args.length > 1 ? args[1] : "build/smoke-fixtures");        Files.createDirectories(outDir);

        for (int i = 1; i <= count; i++) {
            String number = String.format("%04d", i);
            String title = "Smoke Book " + number;
            String author = FIRST[i % FIRST.length] + " " + LAST[i % LAST.length];
            writeEpub(outDir.resolve("smoke-" + number + ".epub"), i, title, author);
        }
        System.out.println("created " + count + " EPUB(s) in " + outDir.toAbsolutePath());
        System.out.println("next: adb push '" + outDir.toAbsolutePath() + "'/. /sdcard/Download/ereader-smoke/");
    }

    private static void writeEpub(Path path, int index, String title, String author) throws IOException {
        byte[] mimetype = "application/epub+zip".getBytes(StandardCharsets.US_ASCII);

        Map<String, byte[]> rest = new LinkedHashMap<>();
        rest.put("META-INF/container.xml", container().getBytes(StandardCharsets.UTF_8));
        rest.put("OEBPS/content.opf", opf(index, title, author).getBytes(StandardCharsets.UTF_8));
        rest.put("OEBPS/chapter1.xhtml", chapter(index, title).getBytes(StandardCharsets.UTF_8));

        try (OutputStream file = Files.newOutputStream(path);
             ZipOutputStream zip = new ZipOutputStream(file)) {
            // OCF: mimetype FIRST and STORED. Both are mandatory; a zip of the right files is not an EPUB.
            ZipEntry entry = new ZipEntry("mimetype");
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(mimetype.length);
            entry.setCompressedSize(mimetype.length);
            CRC32 crc = new CRC32();
            crc.update(mimetype);
            entry.setCrc(crc.getValue());
            zip.putNextEntry(entry);
            zip.write(mimetype);
            zip.closeEntry();

            for (Map.Entry<String, byte[]> e : rest.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
    }

    private static String chapter(int index, String title) {
        StringBuilder body = new StringBuilder();
        for (int p = 0; p < 6; p++) {
            body.append("<p>").append(paragraph(index * 100 + p, 60 + p * 7)).append("</p>\n    ");
        }
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <head><title>%s</title></head>
            <body>
                <h1>%s</h1>
                %s
            </body>
            </html>
            """.formatted(escape(title), escape(title), body);
    }

    /** Real word shapes, so the collator and the layout do real work instead of sorting "Book 1..N". */
    private static String paragraph(int seed, int words) {
        Random random = new Random(seed);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words; i++) {
            if (i > 0) sb.append(' ');
            sb.append(WORDS[random.nextInt(WORDS.length)]);
            if (random.nextInt(12) == 0) sb.append(',');
        }
        return sb.append('.').toString();
    }

    private static String opf(int index, String title, String author) {
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="uid">urn:uuid:00000000-0000-4000-8000-%012d</dc:identifier>
                <dc:title>%s</dc:title>
                <dc:creator>%s</dc:creator>
                <dc:language>en</dc:language>
                <meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
              </metadata>
              <manifest>
                <item id="chapter1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine>
                <itemref idref="chapter1"/>
              </spine>
            </package>
            """.formatted(index, escape(title), escape(author));
    }

    private static String container() {
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
            """;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
