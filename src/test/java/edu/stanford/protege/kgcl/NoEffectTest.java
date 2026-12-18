package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Changes that are not rejected but would not change the ontology, and how they are reported. */
class NoEffectTest {

    private final Pizza pizza = new Pizza();

    private static List<Boolean> noEffect(KgclChangeset cs) {
        return cs.getResults().stream().map(KgclChangeset.Result::hasNoEffect).collect(Collectors.toList());
    }

    @Test
    void anEdgeThatExistsHasNoEffect() {
        KgclChangeset cs = pizza.prepare("create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza");

        assertEquals(List.of(true), noEffect(cs));
        assertTrue(cs.getResults().get(0).isAlreadyTrue());
        assertTrue(cs.getOwlChanges().isEmpty());
        assertFalse(cs.canApply());
        assertEquals("1 KGCL change → 0 OWL changes. 1 change has no effect.", ChangesetReport.summary(cs));
        assertEquals("No effect: create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza\n"
                     + "    already true in the ontology\n",
                     ChangesetDetails.details(cs, Object::toString));
    }

    @Test
    void renamingToTheSameLabelHasNoEffect() {
        KgclChangeset cs = pizza.prepare("rename pizza:Margherita from 'margherita' to 'margherita'");

        assertEquals(List.of(true), noEffect(cs));
    }

    @Test
    void movingToTheSameParentHasNoEffect() {
        assertEquals(List.of(true), noEffect(pizza.prepare("move pizza:Margherita from pizza:NamedPizza to pizza:NamedPizza")));
    }

    @Test
    void theSecondOfTwoIdenticalLinesHasNoEffect() {
        KgclChangeset cs = pizza.prepare("add pizza:Margherita to subset pizza:classic\n"
                                         + "add pizza:Margherita to subset pizza:classic");

        assertEquals(List.of(false, true), noEffect(cs));
        assertEquals(1, cs.getOwlChanges().size());
        assertTrue(cs.canApply());
        assertEquals("2 KGCL changes → 1 OWL change. 1 change has no effect.", ChangesetReport.summary(cs));
    }

    @Test
    void anUnknownEntityGetsAHint() {
        KgclChangeset cs = pizza.prepare("delete pizza:Calzone");

        assertFalse(cs.getResults().get(0).isAlreadyTrue());
        assertTrue(ChangesetDetails.details(cs, Object::toString).contains("the entity may not exist"));
    }

    @Test
    void rejectedChangesAreNotCountedAsWithoutEffect() {
        KgclChangeset cs = pizza.prepare("rename pizza:Pizza from 'nope' to 'pie'");

        assertTrue(cs.getResults().get(0).isRejected());
        assertEquals(List.of(false), noEffect(cs));
    }

    @Test
    void rejectedNoEffectAndAppliedTogether() {
        KgclChangeset cs = pizza.prepare(String.join("\n",
                "create edge pizza:Margherita rdfs:subClassOf pizza:VegetarianPizza",
                "create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza",
                "rename pizza:Pizza from 'nope' to 'pie'"));

        assertEquals("3 KGCL changes → 1 OWL change. 1 rejected change will be skipped. 1 change has no effect.",
                     ChangesetReport.summary(cs));
    }

    @Test
    void thereIsOneResultPerChangeInOrder() {
        KgclChangeset cs = pizza.prepare("create class pizza:Hawaiian 'hawaiian'\nobsolete pizza:American");

        assertEquals(cs.getChanges(), cs.getResults().stream().map(KgclChangeset.Result::getChange)
                                        .collect(Collectors.toList()));
        assertEquals(cs.getOwlChanges().size(),
                     cs.getResults().stream().mapToInt(r -> r.getOwlChanges().size()).sum());
    }

    @Test
    void appliedOnlyEffectiveChangesStillMeanTheSame() {
        String kgcl = "create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza\n"
                      + "create edge pizza:Margherita rdfs:subClassOf pizza:VegetarianPizza\n"
                      + "rename pizza:Margherita from 'margherita' to 'margherita'";
        pizza.apply(kgcl);

        assertTrue(pizza.isSubClassOf("Margherita", "NamedPizza"));
        assertTrue(pizza.isSubClassOf("Margherita", "VegetarianPizza"));
        assertEquals(java.util.Set.of("margherita", "Margherita"), pizza.labels("Margherita"));
    }

    @Test
    void changingADefinitionToItsOwnTextHasNoEffect() {
        KgclChangeset cs = pizza.prepare("change definition of pizza:Margherita to 'A pizza with tomato and mozzarella.'");

        assertEquals(List.of(true), noEffect(cs));
        assertEquals(java.util.Set.of("A pizza with tomato and mozzarella."), pizza.values("Margherita", Pizza.DEFINITION));
    }
}
