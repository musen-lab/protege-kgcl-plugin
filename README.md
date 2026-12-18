# Protégé KGCL plugin

Edit ontologies in [Protégé](https://protege.stanford.edu) with
[KGCL](https://github.com/INCATools/kgcl), the Knowledge Graph Change Language: short commands such as

```
create class pizza:Hawaiian 'hawaiian'
create edge pizza:Hawaiian rdfs:subClassOf pizza:NamedPizza
create exact synonym 'pizza margherita' for pizza:Margherita
obsolete pizza:American with replacement pizza:Margherita
```

The plugin uses [KGCL-Java](https://github.com/gouttegd/kgcl-java) to read KGCL and to turn it into OWL
changes, and applies them through Protégé, so that a KGCL run can be undone like any other edit.

## Current registry and chat demo

This integration branch targets the Java 25 Protégé 6 build used by the query-tool demo.
It adapts the three existing agent tools to the typed registry:

- `propose_kgcl`: validates and previews a proposal, then opens KGCL Review. Applies nothing.
- `list_kgcl_files`: lists recent change files and files beside the active ontology.
- `open_kgcl_file`: opens a listed file, or a file selected by the user, for review.

Arguments and immutable results are declared in `KgclToolContracts`. The registry's JSON service
handles conversion and validation. Jackson annotations are imported from the same bundle as the
registry uses; the remaining KGCL dependencies stay private. No chat or model library is embedded.
Desktop state is read on Swing's thread, preview work runs on the caller's worker thread, and view
opening completes before a tool reports success. Apply all and Undo use the existing KGCL code.

Build with `mvn verify` after installing the current Protégé AI API/core artifacts. Copy the resulting
plugin jar into the same desktop as `protege-llm-plugin` and `protege-llm-chat-plugin`, then restart.
With pizza.owl open, ask the chat:

> Find Margherita and propose adding the definition 'A demo definition for review.' Open it for review without applying it.

Inspect the KGCL Review tab. The ontology should still be unchanged. Apply there, ask the chat to
read Margherita's annotations again, and use Edit > Undo to restore the starting state.

`scripts/CheckChatDemo.java` takes the desktop directory, UI/model/chat/KGCL plugin jars, and pizza.owl.
It resolves actual OSGi bundles, checks all 22 tools, and runs a KGCL preview into a real review session.
Append `--model` to test the local `qwen3:14b` model at `http://localhost:11434/v1`. The check uses an
in-memory fixture and a review-session callback; it does not click or open a desktop review window.

## Using it

**Tools → Apply KGCL...** opens a dialog for the active ontology.

- Type or paste KGCL, or **Open…** a `.kgcl` file.
- **Check** is a preview: it shows what the text would do, without changing anything: a one-line summary, then every
  rejected change with its reason, every change that would have no effect, and every OWL axiom that would
  be added (`+`) or removed (`-`).
- **Apply** checks again (the ontology may have changed since) and applies the changes. **Edit → Undo**
  reverts the whole run in one step. Rejected changes are skipped; the others are applied.
- **Save…** saves the text. **Save rejected…** saves the changes that were rejected, each preceded by
  the reason as a `#` comment, so they can be fixed and applied later (the ROBOT `.rej` convention).

Identifiers can be CURIEs with the ontology's own prefixes (`pizza:Margherita`), full IRIs in angle
brackets, or labels in quotes (`'margherita'`). Files are read and written as UTF-8.

### Reviewing a change list

The **KGCL Review** tab (**Window → Tabs → KGCL Review**) shows a change list line by line, next to the class
hierarchy, before anything is applied. The view alone is **Window → Views → Ontology views → KGCL review**.

- **Open…** a `.kgcl` file or **Paste** KGCL text. The list is checked in the background (with **Cancel**);
  Protégé keeps responding. Lines with a syntax error are listed too, and the other lines are still checked.
- Each line gets a status: *will apply*, *already true*, *already exists* (it creates something the ontology has),
  *nothing to do*, *rejected* (with the reason) or *syntax error*, shown with its own icon (→ = ≡ – ✕ !) as well
  as its name. Lines that already exist are counted with the already true ones. The counts above the list are also check
  boxes: untick one to hide those lines.
- Click a column header to sort (again for descending, a third time for the input order, which is the order the
  changes would be applied in). **Group by** type, status or entity; a click on a group header collapses it.
  **Search** finds lines whose KGCL, or whose entities' names, IRIs or IDs (`GO_0008150` or `GO:0008150`),
  contain every word.
- The right side shows the selected line: its status and KGCL, then **Before / after** for the entity it is
  about (labels, synonyms, definitions, parents as small trees, …), with removed facts struck through and marked
  `−`, added ones marked `+`, and for a replaced text only the changed words marked. **Axioms** lists the OWL
  axioms the line would remove and add, in the same place. Entity names are links: a click selects the entity in
  Protégé.
- **Previous** and **Next** (or Option/Alt+Up and Down) step through the lines shown, with "n of N". With
  **Follow in hierarchy** on, Protégé selects the entity of the line, a moment after the last step, so the class
  hierarchy and the other views show it. The hierarchy shows the ontology as it is now; the after state is in the
  detail. For a class the list creates, it shows the nearest existing parent, and the detail says so.
- **Apply all** applies the lines that are not rejected, as one undo step, like **Tools → Apply KGCL...**. It is
  off while any line has a syntax error. The list then stays, with those lines marked ✓ *applied*; the others keep
  their status and reason. After any change to the ontology the list says it is out of date;
  **Re-check** checks it again.

Every line is checked against the ontology as it is before the list (see *Batch semantics* below), so a line
that removes a synonym an earlier line of the same list adds is rejected. That is expected; run such lines
separately.

### Individuals

KGCL-Java creates individuals (`create instance <IRI> 'label'`), but takes edges between classes only and does not
delete individuals. The plugin adds both (`IndividualChanges`):

```
create instance geo:Budapest 'Budapest'
create edge geo:Budapest rdf:type geo:City
create edge geo:Budapest geo:locatedIn geo:Hungary
delete edge geo:Budapest geo:locatedIn geo:Hungary
delete geo:Budapest
```

Data values (a population) cannot be written in KGCL. `move` and `change relationship` are for classes; for an
individual, delete the edge and create the new one.

## Installing

Requires the Java 25 Protégé 6 build (OWL API 5) with the current typed tool registry. (The branch `feat/t6.4-review-session` is the
Protégé 5.6 line, with OWL API 4, KGCL-Java 1.0.4 and Java 11.)

```bash
mvn clean verify
```

Copy `target/protege-kgcl-plugin-<version>.jar` into Protégé's `plugins` folder (on macOS,
`Protégé.app/Contents/plugins`) and restart Protégé. **Tools** then has **Apply KGCL...**.

## How it works

| Class | Role |
|---|---|
| `KgclChangeset` | Parses KGCL and translates it into OWL changes for one ontology. Applies nothing. Keeps one `Result` per KGCL change: its OWL changes, its rejection, or that it has no effect. |
| `ChangesetReport` | Turns a changeset into the summary and detail text the dialog shows. |
| `KgclFiles` | Reads and writes KGCL files as UTF-8, including the rejected-changes file (with KGCL-Java's `KGCLWriter`). |
| `IndividualChanges` | The edges and the deletion of individuals, which KGCL-Java does not do. |
| `ApplyKgclDialog`, `ApplyKgclAction` | The dialog and its Tools-menu entry (`plugin.xml`). |
| `KgclApplier` | Applies a changeset through Protégé, for the dialog and the review view alike. |
| `ReviewSession`, `ReviewItem` | A change list under review: one item per line, unchanged until the list is applied (status, reason, its own added and removed axioms, the entities it uses, what the hierarchy follows). Watches the ontology to say when it is out of date. |
| `KgclLines`, `ReferenceIndex` | Reading KGCL line by line, so every change knows its line and good lines survive a bad one; an index that answers KGCL-Java's whole-ontology lookups fast. |
| `EntityFacts`, `ChangeDescriber`, `ChangeDescription` | What an entity looks like before and after a line, without applying it, and how each change type is described (one method per KGCL command, through KGCL-Java's change visitor). |
| `KgclReviewView`, `KgclReviewTab` | The view and its tab (`plugin.xml`, `viewconfig-kgclreviewtab.xml`). |
| `ReviewTableModel`, `ReviewRowSorter`, `ReviewRenderers` | The change list: sorting, grouping, filtering and search in the model; header clicks and arrows; status icons and group headers. |
| `ChangeDetailHtml`, `ChangeDetailPanel`, `DescriptionCache` | The detail: HTML made from a description (word diff, parent trees, axioms), its fixed layout, and the last few descriptions. |
| `SelectionFollower` | Sends the selected line's entity to Protégé's selection after a short pause. |
| `KgclReview`, `KgclReviews`, `ReviewExtension`, `ReviewColumn`, `ReviewDetailSection` | How other code (accept and reject, the chat panel) opens lists in the view and adds columns, detail sections, toolbar actions and per-item data. |

### Design decisions

**A plugin, not part of Protégé's core.** The KGCL feature, and its dependencies, stay optional, and it
can be released on its own schedule.

**Not KGCL-Java's `OntologyPatcher`.** `OntologyPatcher` translates the changes and applies them in the
same call. The plugin needs a step in between: to show what a text would do before anything changes, to
keep a result for every KGCL change, to reject or drop changes that KGCL-Java lets through (see below),
and to leave out every OWL change of a rejected change. So it uses KGCL-Java's `DirectOWLTranslator` to
get the OWL changes, and applies them with `OWLModelManager.applyChanges`, which rewrites and minimises
them as it does for any edit in Protégé. It makes one call per run, so that one KGCL run is one undo
step. `UndoTest` checks this with Protégé's own history classes.

**Batch semantics.** The whole text is translated before anything is applied. A line can use entities
created by earlier lines (by ID or by their new label), but does not see the axioms earlier lines add
or remove: `create edge A rdfs:subClassOf B` followed by `move A from B to C` rejects the move. A line
that would act on something an earlier line removed (a `move` after `delete edge`, the same removal
twice) is rejected too, so a text never does more than running its lines one by one would. Run such
lines separately instead. `BatchSemanticsTest` pins this.

**"No effect" is reported, not hidden.** KGCL-Java ignores some changes without rejecting them (for
example, deleting a class that does not exist), and turns changes that are already true into OWL
changes that do nothing. The plugin keeps only OWL changes that change the ontology, and lists the
others as having no effect, so that the counts the user sees are real.

**Unknown classes are rejected.** KGCL-Java checks the classes it looks up by name in the ontology as
loaded. The plugin also rejects a change that would add an axiom about a class deleted by an earlier
line, an obsolete replacement or annotation edge whose target does not exist, and a second creation of
an entity an earlier line already created. A rejected change is reported as the user wrote it, even when KGCL-Java
rejected only a part of it, and it contributes no OWL changes.

**A missing final newline is added.** KGCL-Java's grammar wants every line of a multi-line text to end
with a newline; text typed into a dialog usually doesn't.

**`AUTOID:` identifiers are not supported yet.** KGCL-Java can mint IDs for new entities from an ID
policy; a changeset that uses `AUTOID:` is refused with a message until the plugin is connected to
Protégé's entity-ID settings.

**The review only reads.** Opening a list previews every line, as **Check** does, and applies nothing
until **Apply all**. The preview runs off the Swing thread; an edit made meanwhile marks the result out of
date instead of being blocked. Nothing is re-checked automatically, so a long list does not run again on
every edit elsewhere.

**The view does not jump.** Every part of the toolbar and the detail keeps its size whatever it shows:
counts, the source name and "n of N" have fixed widths, the detail's header a fixed height, **Before / after**
and **Axioms** share one place, and added detail sections keep the height they had when added.

**Sorting and grouping are done in the table model.** Group headers are rows of the model rather than a tree,
so Swing still paints only the visible rows; header clicks go through a `RowSorter` that only shows the arrows.
Cells read text worked out once per line and never call the OWL API. A line's before and after is described
only when it is selected.

**Other code plugs in without changing the view.** `KgclReviews.register` installs a `ReviewExtension` in
every review view; through `KgclReview` it can open a list (KGCL text, or KGCL-Java `Change` objects, which are
written as KGCL text first), follow the selection, add columns (the view's own five are `ReviewColumn`s too),
detail sections and toolbar actions, and attach its own data to items. The bundle exports no package, so
this is for code in this plugin.

### Known issues in KGCL-Java 1.0.4 and 1.1.0

Pinned in `KgclCoreQuirksTest`, so that an upgrade that changes them is noticed (all still hold in 1.1.0):

- `create edge` rejects a class from an imported ontology, and `owl:Thing`, as "not found in signature":
  KGCL-Java looks for an edge's classes in the ontology itself, not in its imports.
- `add definition` on a term that has one adds a second definition.
- `delete` only knows classes; for a property it does nothing (reported as no effect). Individuals are the plugin's own.
- An undeclared prefix (`foo:A`) is reported as a missing class, not as a syntax error; a hyphen in a
  CURIE is a syntax error (use the full IRI).

Fixed in 1.0.4, after being reported: changing a definition to its current text deleted it
([gouttegd/kgcl-java#10](https://github.com/gouttegd/kgcl-java/issues/10)), and `create edge` did not
check its second class ([gouttegd/kgcl-java#11](https://github.com/gouttegd/kgcl-java/issues/11)).

## Building and testing

```bash
mvn clean verify
```

runs the unit tests (every KGCL command, undo, batch semantics, unusual input, round trips, files, the
review's model, descriptions and layout) and then the integration tests. `ReviewPerformanceIT` times the
review on 10,000 lines against a generated ontology of 50,000 classes (preview under 10 s; sorting, grouping,
filtering and search under 200 ms; describing a line under 100 ms; under 200 MB). `BundleManifestIT` checks
the built bundle: what it embeds (KGCL-Java and its
dependencies, one Jackson version), what it must not embed (the OWL API, slf4j and Guava come from
Protégé), and the package imports Protégé's OSGi container resolves. Tests use a small pizza ontology
under `example.invalid`, like Protégé's own tests.

The bundle embeds KGCL-Java 1.1.0 and its dependencies: LinkML-Java, Dicer, ANTLR 4 runtime, Jackson
and SnakeYAML.

## License

BSD 2-Clause, see [LICENSE](LICENSE). KGCL-Java and Dicer are BSD 3-Clause; the other embedded libraries
are BSD or Apache 2.0.
