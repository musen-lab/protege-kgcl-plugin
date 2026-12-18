package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceLinesTest {

    private final Pizza pizza = new Pizza();

    private List<Integer> lines(KgclChangeset cs) {
        return cs.getResults().stream().map(KgclChangeset.Result::getLine).collect(Collectors.toList());
    }

    /** The lines with errors. KGCL-Java often reports two errors for one bad line. */
    private List<Integer> errorLines(KgclChangeset cs) {
        return cs.getSyntaxErrors().stream().map(e -> e.getLine()).distinct().collect(Collectors.toList());
    }

    @Test
    void eachResultKnowsItsLine() {
        KgclChangeset cs = pizza.prepare("# Pizza edits\n"
                                         + "create exact synonym 'a' for pizza:Margherita\n"
                                         + "\n"
                                         + "    create exact synonym 'b' for pizza:American\n");

        assertEquals(List.of(2, 4), lines(cs));
    }

    @Test
    void windowsLineEndingsKeepTheLines() {
        KgclChangeset cs = pizza.prepare("create exact synonym 'a' for pizza:Margherita\r\n\r\n"
                                         + "create exact synonym 'b' for pizza:American\r\n");

        assertEquals(List.of(1, 3), lines(cs));
    }

    @Test
    void aTextMaySpanLines() {
        KgclChangeset cs = pizza.prepare("change definition of pizza:Margherita to 'First line.\nSecond line.'\n"
                                         + "create exact synonym 'a' for pizza:American\n");

        assertTrue(cs.getSyntaxErrors().isEmpty(), cs.getSyntaxErrors().toString());
        assertEquals(List.of(1, 3), lines(cs));
    }

    @Test
    void aHashInsideATextOrAnIriIsNotAComment() {
        KgclChangeset cs = pizza.prepare("create exact synonym 'number #1' for pizza:Margherita\n"
                                         + "create exact synonym 'b' for <" + Pizza.NS + "American>\n");

        assertTrue(cs.getSyntaxErrors().isEmpty(), cs.getSyntaxErrors().toString());
        assertEquals(2, cs.getResults().size());
    }

    @Test
    void anEscapedQuoteDoesNotEndTheText() {
        KgclChangeset cs = pizza.prepare("create exact synonym 'Napoli\\'s own' for pizza:Margherita\n"
                                         + "create exact synonym 'b' for pizza:American\n");

        assertTrue(cs.getSyntaxErrors().isEmpty(), cs.getSyntaxErrors().toString());
        assertEquals(List.of(1, 2), lines(cs));
    }

    @Test
    void aBadLineDoesNotHideTheOthers() {
        KgclChangeset cs = pizza.prepare("create exact synonym 'a' for pizza:Margherita\n"
                                         + "renam pizza:Margherita from 'margherita' to 'x'\n"
                                         + "create exact synonym 'b' for pizza:American\n");

        assertEquals(List.of(2), errorLines(cs));
        assertEquals(2, cs.getChanges().size());
        assertEquals(List.of(1, 3), lines(cs));
        assertFalse(cs.canApply(), "nothing is applied until every line is fixed");
    }

    @Test
    void theApplyDialogStillShowsOnlyTheErrors() {
        KgclChangeset cs = pizza.prepare("create exact synonym 'a' for pizza:Margherita\n"
                                         + "renam pizza:Margherita from 'margherita' to 'x'\n");

        assertTrue(ChangesetDetails.details(cs, Object::toString).lines().allMatch(l -> l.startsWith("line 2")));
    }

    @Test
    void anUnclosedQuoteOnlyBreaksItsOwnLine() {
        KgclChangeset cs = pizza.prepare("create exact synonym 'a for pizza:Margherita\n"
                                         + "create exact synonym 'b' for pizza:American\n");

        assertEquals(List.of(1), errorLines(cs));
        assertEquals(1, cs.getChanges().size());
    }

    @Test
    void anErrorAfterAMultiLineTextHasTheRightLine() {
        KgclChangeset cs = pizza.prepare("change definition of pizza:Margherita to 'One.\nTwo.\nThree.'\n"
                                         + "renam pizza:Margherita from 'margherita' to 'x'\n");

        assertEquals(List.of(4), errorLines(cs));
    }
}
