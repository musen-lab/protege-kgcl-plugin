package edu.stanford.protege.kgcl;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * A small pizza ontology for tests, with OBO-style synonyms and definitions, so that every kind of
 * KGCL change has something to work on.
 */
final class Pizza {

    // example.invalid, as in Protégé's own test ontologies: the domain can never resolve.
    static final String NS = "http://example.invalid/ontologies/pizza/pizza.owl#";
    static final String SYNONYM = "http://www.geneontology.org/formats/oboInOwl#hasExactSynonym";
    static final String DEFINITION = "http://purl.obolibrary.org/obo/IAO_0000115";
    static final String IN_SUBSET = "http://www.geneontology.org/formats/oboInOwl#inSubset";

    private static final String TURTLE = String.join("\n",
            "@prefix pizza: <" + NS + "> .",
            "@prefix owl: <http://www.w3.org/2002/07/owl#> .",
            "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .",
            "@prefix oboInOwl: <http://www.geneontology.org/formats/oboInOwl#> .",
            "@prefix IAO: <http://purl.obolibrary.org/obo/IAO_> .",
            "<http://example.invalid/ontologies/pizza/pizza.owl> a owl:Ontology .",
            "IAO:0000115 a owl:AnnotationProperty .",
            "oboInOwl:hasExactSynonym a owl:AnnotationProperty .",
            "oboInOwl:inSubset a owl:AnnotationProperty .",
            "pizza:classic a owl:AnnotationProperty ; rdfs:label \"classic\" .",
            "pizza:hasTopping a owl:ObjectProperty ; rdfs:label \"has topping\" .",
            "pizza:hasIngredient a owl:ObjectProperty ; rdfs:label \"has ingredient\" .",
            "pizza:Food a owl:Class ; rdfs:label \"food\" .",
            "pizza:Pizza a owl:Class ; rdfs:label \"pizza\" ; rdfs:subClassOf pizza:Food .",
            "pizza:NamedPizza a owl:Class ; rdfs:label \"named pizza\" ; rdfs:subClassOf pizza:Pizza .",
            "pizza:VegetarianPizza a owl:Class ; rdfs:label \"vegetarian pizza\" ; rdfs:subClassOf pizza:Pizza .",
            "pizza:Margherita a owl:Class ; rdfs:label \"margherita\", \"Margherita\"@it ;",
            "    rdfs:subClassOf pizza:NamedPizza ;",
            "    oboInOwl:hasExactSynonym \"pizza margherita\" ;",
            "    IAO:0000115 \"A pizza with tomato and mozzarella.\" .",
            "pizza:American a owl:Class ; rdfs:label \"american\" ; rdfs:subClassOf pizza:NamedPizza .",
            "pizza:PizzaTopping a owl:Class ; rdfs:label \"pizza topping\" ; rdfs:subClassOf pizza:Food .",
            "pizza:TomatoTopping a owl:Class ; rdfs:label \"tomato topping\" ; rdfs:subClassOf pizza:PizzaTopping .",
            "pizza:MozzarellaTopping a owl:Class ; rdfs:label \"mozzarella topping\" ;",
            "    rdfs:subClassOf pizza:PizzaTopping , [ a owl:Restriction ; owl:onProperty pizza:hasIngredient ;",
            "                                           owl:someValuesFrom pizza:Food ] .");

    final OWLOntologyManager manager;
    final OWLOntology ontology;
    final OWLDataFactory factory;

    Pizza() {
        manager = OWLManager.createOWLOntologyManager();
        factory = manager.getOWLDataFactory();
        try {
            ontology = manager.loadOntologyFromOntologyDocument(new StringDocumentSource(TURTLE));
        } catch (OWLOntologyCreationException e) {
            throw new IllegalStateException(e);
        }
    }

    KgclChangeset prepare(String kgcl) {
        return KgclChangeset.prepare(kgcl, ontology, new StructuralReasonerFactory().createReasoner(ontology));
    }

    /** Prepares, checks that nothing was refused, and applies. */
    KgclChangeset apply(String kgcl) {
        KgclChangeset cs = prepare(kgcl);
        if (!cs.canApply() || !cs.getRejectedChanges().isEmpty()) {
            throw new AssertionError("not cleanly applicable: " + ChangesetDetails.details(cs, Object::toString));
        }
        manager.applyChanges(cs.getOwlChanges());
        return cs;
    }

    OWLClass cls(String name) {
        return factory.getOWLClass(IRI.create(NS + name));
    }

    boolean isSubClassOf(String sub, String sup) {
        return ontology.containsAxiom(factory.getOWLSubClassOfAxiom(cls(sub), cls(sup)));
    }

    /** The lexical values of one annotation property on a class, e.g. its labels. */
    Set<String> values(String cls, String property) {
        return ontology.getAnnotationAssertionAxioms(cls(cls).getIRI()).stream()
                       .filter(ax -> ax.getProperty().getIRI().toString().equals(property))
                       .map(OWLAnnotationAssertionAxiom::getValue)
                       .map(v -> v instanceof OWLLiteral ? ((OWLLiteral) v).getLiteral() : v.toString())
                       .collect(Collectors.toSet());
    }

    Set<String> labels(String cls) {
        return values(cls, "http://www.w3.org/2000/01/rdf-schema#label");
    }
}
