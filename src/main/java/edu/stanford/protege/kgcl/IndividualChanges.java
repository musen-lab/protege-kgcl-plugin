package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.model.Change;
import org.incenp.obofoundry.kgcl.model.Edge;
import org.incenp.obofoundry.kgcl.model.EdgeChange;
import org.incenp.obofoundry.kgcl.model.EdgeCreation;
import org.incenp.obofoundry.kgcl.model.EdgeDeletion;
import org.incenp.obofoundry.kgcl.model.NodeDeletion;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLNamedIndividual;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.RemoveAxiom;
import org.semanticweb.owlapi.vocab.OWLRDFVocabulary;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What KGCL-Java (1.1.0) does not do for individuals: {@code create edge <Budapest> rdf:type <City>}
 * and {@code create edge <Budapest> <locatedIn> <Hungary>}, the same with {@code delete edge}, and
 * {@code delete <Budapest>}.
 *
 * KGCL-Java takes edges between classes only and rejects these with "Class ... not found", and its
 * delete does nothing to an individual. Everything else about one (creation, label, synonyms,
 * definition, obsoletion) it does itself. Once it does these too, this class can go.
 */
final class IndividualChanges {

    private static final IRI TYPE = OWLRDFVocabulary.RDF_TYPE.getIRI();
    private static final IRI SUBCLASS_OF = OWLRDFVocabulary.RDFS_SUBCLASS_OF.getIRI();

    /** The OWL changes of a line, or why there are none ({@code problem}, else null). */
    record Translation(List<OWLOntologyChange> changes, String problem) {
    }

    private final OWLOntology ontology;
    private final OWLDataFactory factory;
    private final Predicate<OWLEntity> known;

    /**
     * @param known Whether an entity is in the ontology or its imports, given the earlier lines.
     */
    IndividualChanges(OWLOntology ontology, Predicate<OWLEntity> known) {
        this.ontology = ontology;
        this.factory = ontology.getOWLOntologyManager().getOWLDataFactory();
        this.known = known;
    }

    /** Translates an edge or a deletion of an individual; null for any other change, which is KGCL-Java's. */
    Translation translate(Change change) {
        if (change instanceof NodeDeletion) {
            IRI node = IRI.create(((NodeDeletion) change).getAboutNode().getId());
            return isIndividual(node) && !known.test(factory.getOWLClass(node)) ? deletion(node) : null;
        }
        if (!(change instanceof EdgeChange) || ((EdgeChange) change).getAboutEdge() == null) {
            return null;
        }
        Edge edge = ((EdgeChange) change).getAboutEdge();
        boolean createsOrDeletes = change instanceof EdgeCreation || change instanceof EdgeDeletion;
        if (edge.getSubject() == null
            || createsOrDeletes && (edge.getPredicate() == null || edge.getObject() == null)) {
            return null;
        }
        IRI subject = IRI.create(edge.getSubject().getId());
        if (!createsOrDeletes) {   // move, or change relationship
            return isIndividual(subject) && !known.test(factory.getOWLClass(subject))
                    ? problem(subject.toQuotedString() + " is an individual: use delete edge and create edge instead")
                    : null;
        }
        IRI object = IRI.create(edge.getObject().getId());
        IRI predicate = IRI.create(edge.getPredicate().getId());
        boolean isClass = known.test(factory.getOWLClass(subject));
        if (TYPE.equals(predicate) && isClass && !isIndividual(subject)) {
            return problem(subject.toQuotedString() + " is a class: use rdfs:subClassOf. rdf:type is for individuals");
        }
        if (change instanceof EdgeCreation && isClass && !isIndividual(subject) && isIndividual(object)
            && !known.test(factory.getOWLClass(object))
            && (SUBCLASS_OF.equals(predicate) || known.test(factory.getOWLObjectProperty(predicate)))) {
            return problem(object.toQuotedString() + " is an individual: a class can only be linked to another class");
        }
        // An IRI may name both a class and an individual; only rdf:type then says which is meant.
        if (!isIndividual(subject) && !TYPE.equals(predicate) || isClass && !TYPE.equals(predicate)) {
            return null;
        }
        if (!isIndividual(subject)) {
            return problem("Individual " + subject.toQuotedString() + " not found in signature");
        }
        if (SUBCLASS_OF.equals(predicate)) {
            return problem(subject.toQuotedString() + " is an individual: use rdf:type to give it a class. "
                           + "rdfs:subClassOf is for classes");
        }
        return change instanceof EdgeCreation ? creation(subject, predicate, object)
                                              : deletion(subject, predicate, object);
    }

    private boolean isIndividual(IRI iri) {
        return known.test(factory.getOWLNamedIndividual(iri));
    }

    private Translation creation(IRI subject, IRI predicate, IRI object) {
        OWLNamedIndividual individual = factory.getOWLNamedIndividual(subject);
        if (TYPE.equals(predicate)) {
            OWLClass type = factory.getOWLClass(object);
            return known.test(type) ? add(factory.getOWLClassAssertionAxiom(type, individual))
                                    : problem("Class " + object.toQuotedString() + " not found in signature");
        }
        OWLObjectProperty property = factory.getOWLObjectProperty(predicate);
        if (known.test(property)) {
            if (isIndividual(object)) {
                return add(factory.getOWLObjectPropertyAssertionAxiom(property, individual,
                                                                      factory.getOWLNamedIndividual(object)));
            }
            return problem(known.test(factory.getOWLClass(object))
                    ? object.toQuotedString() + " is a class: an individual can only be linked to another individual"
                    : "Individual " + object.toQuotedString() + " not found in signature");
        }
        if (known.test(factory.getOWLAnnotationProperty(predicate))) {
            return add(factory.getOWLAnnotationAssertionAxiom(factory.getOWLAnnotationProperty(predicate), subject,
                                                              object));
        }
        return problem("Object property " + predicate.toQuotedString() + " not found in signature");
    }

    /** Removes what the ontology says, with whatever annotations the axiom has. */
    private Translation deletion(IRI subject, IRI predicate, IRI object) {
        OWLNamedIndividual individual = factory.getOWLNamedIndividual(subject);
        List<OWLAxiom> edges = new ArrayList<>();
        if (TYPE.equals(predicate)) {
            ontology.getClassAssertionAxioms(individual).stream()
                    .filter(axiom -> axiom.getClassExpression().equals(factory.getOWLClass(object)))
                    .forEach(edges::add);
        } else {
            ontology.getObjectPropertyAssertionAxioms(individual).stream()
                    .filter(axiom -> axiom.getProperty().equals(factory.getOWLObjectProperty(predicate))
                                     && axiom.getObject().equals(factory.getOWLNamedIndividual(object)))
                    .forEach(edges::add);
            ontology.getAnnotationAssertionAxioms(subject).stream()
                    .filter(axiom -> axiom.getProperty().getIRI().equals(predicate) && axiom.getValue().equals(object))
                    .forEach(edges::add);
        }
        if (edges.isEmpty()) {
            return problem("No edge found between " + subject.toQuotedString() + " and " + object.toQuotedString());
        }
        return remove(edges);
    }

    /** Removes everything the ontology says about an individual, and what points to it. */
    private Translation deletion(IRI iri) {
        Set<OWLAxiom> axioms = new LinkedHashSet<>(ontology.getReferencingAxioms(factory.getOWLNamedIndividual(iri)));
        axioms.addAll(ontology.getAnnotationAssertionAxioms(iri));
        return axioms.isEmpty() ? problem(iri.toQuotedString() + " is not in this ontology itself, so it cannot be deleted")
                                : remove(axioms);
    }

    private Translation remove(Collection<OWLAxiom> axioms) {
        List<OWLOntologyChange> changes = new ArrayList<>();
        axioms.forEach(axiom -> changes.add(new RemoveAxiom(ontology, axiom)));
        return new Translation(changes, null);
    }

    private Translation add(OWLAxiom axiom) {
        return new Translation(List.of(new AddAxiom(ontology, axiom)), null);
    }

    private static Translation problem(String reason) {
        return new Translation(List.of(), reason);
    }
}
