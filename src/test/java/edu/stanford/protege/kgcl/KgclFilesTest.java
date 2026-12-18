package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KgclFilesTest {

    private final Pizza pizza = new Pizza();

    @TempDir
    Path dir;

    private static final String MIXED = String.join("\n",
            "create edge pizza:Margherita rdfs:subClassOf pizza:VegetarianPizza",
            "rename pizza:Pizza from 'nope' to 'pie'",
            "create exact synonym 'pizza margherita' for pizza:Margherita",
            "move pizza:American from pizza:VegetarianPizza to pizza:Pizza",
            "add definition 'A calzone.' to pizza:Calzone");

    private static String rejectedText(KgclChangeset cs) throws IOException {
        StringWriter out = new StringWriter();
        KgclFiles.writeRejected(cs.getRejectedChanges(), cs.getPrefixManager(), out);
        return out.toString().replace("\r\n", "\n");
    }

    @Test
    void savedTextIsReadBackExactly() throws IOException {
        Path file = dir.resolve("changes.kgcl");
        String kgcl = "# Pizza edits\ncreate exact synonym 'pizza ai quattro formaggi – ñ 日本'@it for pizza:Margherita\n";

        KgclFiles.write(file, kgcl);

        assertEquals(kgcl, KgclFiles.read(file));
    }

    @Test
    void filesAreUtf8() throws IOException {
        Path file = dir.resolve("changes.kgcl");

        KgclFiles.write(file, "'ñ'");

        assertArrayEquals(new byte[]{'\'', (byte) 0xC3, (byte) 0xB1, '\''}, Files.readAllBytes(file));
    }

    @Test
    void rejectedChangesAreWrittenWithTheirReasons() throws IOException {
        KgclChangeset cs = pizza.prepare(MIXED);

        assertEquals(String.join("\n",
                "# Label \"nope\" not found on <" + Pizza.NS + "Pizza>",
                "rename pizza:Pizza from \"nope\" to \"pie\"",
                "# No edge found between <" + Pizza.NS + "American> and <" + Pizza.NS + "VegetarianPizza>",
                "move pizza:American from pizza:VegetarianPizza to pizza:Pizza",
                "# Node <" + Pizza.NS + "Calzone> not found in signature",
                "add definition \"A calzone.\" to pizza:Calzone",
                ""), rejectedText(cs));
    }

    @Test
    void onlyRejectedChangesAreWritten() throws IOException {
        KgclChangeset cs = pizza.prepare(MIXED);

        String text = rejectedText(cs);

        assertTrue(!text.contains("create edge") && !text.contains("synonym"), text);
    }

    @Test
    void theRejectedFileCanBeReadAgain() throws IOException {
        KgclChangeset cs = pizza.prepare(MIXED);
        Path file = dir.resolve("changes.kgcl.rej");
        KgclFiles.writeRejected(cs.getRejectedChanges(), cs.getPrefixManager(), file);

        KgclChangeset again = pizza.prepare(KgclFiles.read(file));

        assertTrue(again.getSyntaxErrors().isEmpty(), again.getSyntaxErrors().toString());
        assertEquals(render(cs, cs.getRejectedChanges().stream().map(r -> r.getChange()).collect(Collectors.toList())),
                     render(again, again.getChanges()));
    }

    @Test
    void noRejectionsGiveAnEmptyFile() throws IOException {
        assertEquals("", rejectedText(pizza.prepare("create edge pizza:Margherita rdfs:subClassOf pizza:VegetarianPizza")));
    }

    @Test
    void unicodeInRejectedChangesSurvives() throws IOException {
        KgclChangeset cs = pizza.prepare("rename pizza:Pizza from 'pizza ñ' to 'pizza 日本'");
        Path file = dir.resolve("unicode.rej");
        KgclFiles.writeRejected(cs.getRejectedChanges(), cs.getPrefixManager(), file);

        assertTrue(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains("pizza 日本"));
    }

    @Test
    void aByteOrderMarkIsIgnored() throws IOException {
        Path file = dir.resolve("notepad.kgcl");
        Files.write(file, ("\uFEFFcreate exact synonym 'a' for pizza:Margherita\n").getBytes(StandardCharsets.UTF_8));

        KgclChangeset cs = pizza.prepare(KgclFiles.read(file));

        assertTrue(cs.getSyntaxErrors().isEmpty(), cs.getSyntaxErrors().toString());
    }

    @Test
    void aFileThatIsNotUtf8IsReportedAsSuch() throws IOException {
        Path file = dir.resolve("latin1.kgcl");
        Files.write(file, "create exact synonym 'caf\u00e9' for pizza:Margherita\n".getBytes(StandardCharsets.ISO_8859_1));

        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> KgclFiles.read(file));
        assertEquals("the file is not UTF-8 text", e.getMessage());
    }

    @Test
    void theFileIsClosedWhenWritingFails() {
        StringBuilder kgcl = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            kgcl.append("rename pizza:Pizza from 'not ").append(i).append("' to 'pie'\n");
        }
        KgclChangeset cs = pizza.prepare(kgcl.toString());
        boolean[] closed = {false};
        Writer full = new Writer() {
            public void write(char[] buf, int off, int len) throws IOException { throw new IOException("disk full"); }
            public void flush() { }
            public void close() { closed[0] = true; }
        };

        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> KgclFiles.writeRejected(cs.getRejectedChanges(), cs.getPrefixManager(), full));
        assertTrue(closed[0], "the writer must be closed after a failure");
    }

    private static List<String> render(KgclChangeset cs, List<org.incenp.obofoundry.kgcl.model.Change> changes) {
        return changes.stream().map(cs::render).collect(Collectors.toList());
    }
}
