package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.KGCLWriter;
import org.incenp.obofoundry.kgcl.RejectedChange;
import org.semanticweb.owlapi.model.PrefixManager;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Reads and writes KGCL files as UTF-8. */
final class KgclFiles {

    private KgclFiles() {
    }

    static String read(Path file) throws IOException {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (CharacterCodingException e) {
            throw new IOException("the file is not UTF-8 text", e);
        }
    }

    /** Whether a file can be read and holds exactly this text, whichever line ends it uses. */
    static boolean holds(Path file, String kgcl) {
        try {
            return read(file).replace("\r\n", "\n").equals(kgcl.replace("\r\n", "\n"));
        } catch (IOException e) {
            return false;
        }
    }

    /** Saves KGCL text exactly as the user typed it. */
    static void write(Path file, String kgcl) throws IOException {
        Files.writeString(file, kgcl, StandardCharsets.UTF_8);
    }

    /** Writes rejected changes, each preceded by its rejection reason as a comment. */
    static void writeRejected(List<RejectedChange> changes, PrefixManager prefixes, Writer out) throws IOException {
        KGCLWriter writer = new KGCLWriter(out);
        try {
            writer.setPrefixManager(prefixes);
            for (RejectedChange rejected : changes) {
                writer.write(rejected.getReason());
                writer.write(rejected.getChange());
            }
        } finally {
            writer.close();
        }
    }

    static void writeRejected(List<RejectedChange> changes, PrefixManager prefixes, Path file) throws IOException {
        // Not KGCLWriter's file constructors: they use the platform's default encoding.
        writeRejected(changes, prefixes, Files.newBufferedWriter(file, StandardCharsets.UTF_8));
    }
}
