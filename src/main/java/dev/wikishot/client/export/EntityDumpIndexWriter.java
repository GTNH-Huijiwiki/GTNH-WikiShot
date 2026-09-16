package dev.wikishot.client.export;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

/** Appends one durable CSV row immediately after a dump PNG has been written and verified. */
final class EntityDumpIndexWriter {

    private static final String FILE_NAME = "entity-index.csv";
    private static final String HEADER = "registryName,className,englishName,chineseName,pngFile";

    private EntityDumpIndexWriter() {}

    static synchronized File append(BatchExportJob job) throws IOException {
        if (job == null || job.output() == null || !job.dumpIndexEntry) {
            throw new IllegalArgumentException("A successful dump job is required");
        }
        File directory = job.output()
            .getParentFile();
        if (directory == null || !directory.isDirectory()) {
            throw new IOException("Dump output directory does not exist");
        }
        File index = new File(directory, FILE_NAME);
        boolean writeHeader = !index.isFile() || index.length() == 0L;
        try (BufferedWriter writer = new BufferedWriter(
            new OutputStreamWriter(new FileOutputStream(index, true), StandardCharsets.UTF_8))) {
            if (writeHeader) {
                writer.write('\uFEFF');
                writer.write(HEADER);
                writer.newLine();
            }
            writer.write(csv(job.request.subjectId));
            writer.write(',');
            writer.write(csv(job.implementationClass));
            writer.write(',');
            writer.write(csv(job.englishName));
            writer.write(',');
            writer.write(csv(job.chineseName));
            writer.write(',');
            writer.write(
                csv(
                    job.output()
                        .getName()));
            writer.newLine();
            writer.flush();
        }
        return index;
    }

    private static String csv(String value) {
        String text = value == null ? "" : value;
        if (text.indexOf(',') < 0 && text.indexOf('"') < 0 && text.indexOf('\r') < 0 && text.indexOf('\n') < 0) {
            return text;
        }
        return '"' + text.replace("\"", "\"\"") + '"';
    }
}
