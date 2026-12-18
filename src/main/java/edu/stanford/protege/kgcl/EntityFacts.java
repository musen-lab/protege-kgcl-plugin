package edu.stanford.protege.kgcl;

import org.semanticweb.owlapi.model.ClassExpressionType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLClassAssertionAxiom;
import org.semanticweb.owlapi.model.OWLClassExpression;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLObject;
import org.semanticweb.owlapi.model.OWLObjectSomeValuesFrom;
import org.semanticweb.owlapi.model.OWLIndividual;
import org.semanticweb.owlapi.model.OWLObjectPropertyAssertionAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What the ontology says about one entity: its annotations, its parents, its {@code some}
 * relations, and its other class axioms; for an individual, its types and links. Taken before a change, and after it without applying
 * it, the two say what the change does to the entity.
 */
public final class EntityFacts {

    public enum Kind {
        /** An annotation on the entity: label, synonym, definition, deprecated, subset, ... */
        ANNOTATION,
        /** A named superclass. */
        PARENT,
        /** A named class the individual is an instance of. */
        TYPE,
        /** {@code SubClassOf(X, P some C)}, with a named C, or an individual's link to another. */
        RELATION,
        /** Any other axiom with the entity as subclass or instance. */
        OTHER
    }

    /** One thing the ontology says about the entity. */
    public static final class Fact {
        private final Kind kind;
        private final IRI property;
        private final OWLObject value;

        Fact(Kind kind, IRI property, OWLObject value) {
            this.kind = kind;
            this.property = property;
            this.value = value;
        }

        public Kind getKind() {
            return kind;
        }

        /** The annotation or object property, or null for a parent or another axiom. */
        public IRI getProperty() {
            return property;
        }

        /**
         * The annotation value (a literal or an IRI), the parent, type, or related class or individual, or for
         * {@link Kind#OTHER} the axiom itself.
         */
        public OWLObject getValue() {
            return value;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Fact)) {
                return false;
            }
            Fact f = (Fact) o;
            return kind == f.kind && Objects.equals(property, f.property) && value.equals(f.value);
        }

        @Override
        public int hashCode() {
            return Objects.hash(kind, property, value);
        }

        @Override
        public String toString() {
            return kind + (property == null ? "" : " " + property) + " " + value;
        }
    }

    // By kind, then property, then value, so that before and after list facts in the same order.
    private static final Comparator<Fact> ORDER = Comparator.comparing(Fact::getKind)
            .thenComparing(f -> f.property == null ? "" : f.property.toString())
            .thenComparing(f -> f.value.toString());

    private final IRI subject;
    private final boolean exists;
    private final List<Fact> facts;

    private EntityFacts(IRI subject, boolean exists, Collection<Fact> facts) {
        this.subject = subject;
        this.exists = exists;
        List<Fact> sorted = new ArrayList<>(facts);
        sorted.sort(ORDER);
        this.facts = Collections.unmodifiableList(sorted);
    }

    /** What the ontology (with its imports) says about the entity now. */
    public static EntityFacts before(IRI subject, OWLOntology ontology) {
        return of(subject, aboutNow(subject, ontology));
    }

    /** What it would say once the axioms are removed and added; the ontology is only read. */
    public static EntityFacts after(IRI subject, OWLOntology ontology, Collection<OWLAxiom> added,
                                    Collection<OWLAxiom> removed) {
        Set<OWLAxiom> about = aboutNow(subject, ontology);
        about.removeAll(removed);
        for (OWLAxiom axiom : added) {
            if (isAbout(subject, axiom)) {
                about.add(axiom);
            }
        }
        return of(subject, about);
    }

    private static Set<OWLAxiom> aboutNow(IRI subject, OWLOntology ontology) {
        Set<OWLAxiom> about = new LinkedHashSet<>();
        // Indexed lookups only (see EntityKinds): a kind the IRI is not used as gives no axioms.
        List<OWLEntity> kinds = EntityKinds.of(subject, ontology.getOWLOntologyManager().getOWLDataFactory());
        OWLClass asClass = kinds.get(0).asOWLClass();
        OWLIndividual asIndividual = ontology.getOWLOntologyManager().getOWLDataFactory().getOWLNamedIndividual(subject);
        for (OWLOntology o : ontology.getImportsClosure()) {
            about.addAll(o.getAnnotationAssertionAxioms(subject));
            for (OWLEntity entity : kinds) {
                about.addAll(o.getDeclarationAxioms(entity));
            }
            about.addAll(o.getSubClassAxiomsForSubClass(asClass));
            about.addAll(o.getClassAssertionAxioms(asIndividual));
            about.addAll(o.getObjectPropertyAssertionAxioms(asIndividual));
        }
        return about;
    }

    private static boolean isAbout(IRI subject, OWLAxiom axiom) {
        if (axiom instanceof OWLAnnotationAssertionAxiom) {
            return subject.equals(((OWLAnnotationAssertionAxiom) axiom).getSubject());
        }
        if (axiom instanceof OWLDeclarationAxiom) {
            return subject.equals(((OWLDeclarationAxiom) axiom).getEntity().getIRI());
        }
        if (axiom instanceof OWLSubClassOfAxiom) {
            OWLClassExpression sub = ((OWLSubClassOfAxiom) axiom).getSubClass();
            return !sub.isAnonymous() && subject.equals(sub.asOWLClass().getIRI());
        }
        if (axiom instanceof OWLClassAssertionAxiom) {
            return isNamed(subject, ((OWLClassAssertionAxiom) axiom).getIndividual());
        }
        if (axiom instanceof OWLObjectPropertyAssertionAxiom) {
            return isNamed(subject, ((OWLObjectPropertyAssertionAxiom) axiom).getSubject());
        }
        return false;
    }

    private static boolean isNamed(IRI iri, OWLIndividual individual) {
        return individual.isNamed() && iri.equals(individual.asOWLNamedIndividual().getIRI());
    }

    private static EntityFacts of(IRI subject, Set<OWLAxiom> about) {
        boolean exists = false;
        Set<Fact> facts = new LinkedHashSet<>();
        for (OWLAxiom axiom : about) {
            if (axiom instanceof OWLDeclarationAxiom) {
                exists = true;
            } else if (axiom instanceof OWLAnnotationAssertionAxiom) {
                OWLAnnotationAssertionAxiom a = (OWLAnnotationAssertionAxiom) axiom;
                facts.add(new Fact(Kind.ANNOTATION, a.getProperty().getIRI(), a.getValue()));
            } else if (axiom instanceof OWLSubClassOfAxiom) {
                facts.add(subClassFact((OWLSubClassOfAxiom) axiom));
            } else if (axiom instanceof OWLClassAssertionAxiom) {
                facts.add(typeFact((OWLClassAssertionAxiom) axiom));
            } else if (axiom instanceof OWLObjectPropertyAssertionAxiom) {
                facts.add(linkFact((OWLObjectPropertyAssertionAxiom) axiom));
            }
        }
        // An entity used without a declaration still exists, as far as the user is concerned.
        return new EntityFacts(subject, exists || !facts.isEmpty(), facts);
    }

    private static Fact subClassFact(OWLSubClassOfAxiom axiom) {
        OWLClassExpression sup = axiom.getSuperClass();
        if (!sup.isAnonymous()) {
            return new Fact(Kind.PARENT, null, sup.asOWLClass());
        }
        if (sup.getClassExpressionType() == ClassExpressionType.OBJECT_SOME_VALUES_FROM) {
            OWLObjectSomeValuesFrom some = (OWLObjectSomeValuesFrom) sup;
            if (!some.getProperty().isAnonymous() && !some.getFiller().isAnonymous()) {
                return new Fact(Kind.RELATION, some.getProperty().asOWLObjectProperty().getIRI(),
                                some.getFiller().asOWLClass());
            }
        }
        return new Fact(Kind.OTHER, null, axiom.getAxiomWithoutAnnotations());
    }

    private static Fact typeFact(OWLClassAssertionAxiom axiom) {
        OWLClassExpression type = axiom.getClassExpression();
        return type.isAnonymous() ? new Fact(Kind.OTHER, null, axiom.getAxiomWithoutAnnotations())
                                  : new Fact(Kind.TYPE, null, type.asOWLClass());
    }

    private static Fact linkFact(OWLObjectPropertyAssertionAxiom axiom) {
        return axiom.getProperty().isAnonymous() || !axiom.getObject().isNamed()
                ? new Fact(Kind.OTHER, null, axiom.getAxiomWithoutAnnotations())
                : new Fact(Kind.RELATION, axiom.getProperty().asOWLObjectProperty().getIRI(),
                           axiom.getObject().asOWLNamedIndividual());
    }

    public IRI getSubject() {
        return subject;
    }

    /** False when the entity is not in the ontology (before a creation, after a delete). */
    public boolean exists() {
        return exists;
    }

    /** Every fact, ordered by kind, then property, then value. */
    public List<Fact> getFacts() {
        return facts;
    }

    /** The facts of one kind, and for annotations and relations one property. */
    public List<Fact> getFacts(Kind kind, IRI property) {
        List<Fact> selected = new ArrayList<>();
        for (Fact fact : facts) {
            if (fact.kind == kind && (property == null || property.equals(fact.property))) {
                selected.add(fact);
            }
        }
        return selected;
    }

    /** The facts here that {@code other} does not have: added when this is "after". */
    public List<Fact> notIn(EntityFacts other) {
        List<Fact> missing = new ArrayList<>(facts);
        missing.removeAll(other.facts);
        return missing;
    }
}
