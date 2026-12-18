package edu.stanford.protege.kgcl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import static edu.stanford.protege.kgcl.KgclToolContracts.*;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.core.ui.util.UIUtil;
import org.protege.editor.owl.OWLEditorKit;

import javax.swing.SwingUtilities;
import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tool "open_kgcl_file", for Protégé's tool registry: opens a KGCL change list in the Review tab, as
 * the tab's Open… button would. Only locations from list_kgcl_files; without one, the Open dialog
 * lets the user choose. Nothing is applied: the user checks and applies in the tab.
 */
public final class OpenKgclFileToolFactory implements AgentToolFactory<OpenFile, OpenResult> {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final AgentToolDefinition<OpenFile, OpenResult> DEFINITION = new AgentToolDefinition<>(
            "open_kgcl_file", "Open a KGCL change list for review without applying it. Use a location exactly as "
                    + "returned by list_kgcl_files, or omit location to show the Open dialog. Other locations are refused.",
            OpenFile.class, OpenResult.class);

    @Override
    public AgentToolDefinition<OpenFile, OpenResult> getDefinition() { return DEFINITION; }

    @Override
    public AgentTool<OpenFile, OpenResult> createTool(OWLEditorKit editorKit) {
        return KgclAgentTools.tool(DEFINITION, input -> {
            String location = input.location() == null || input.location().isBlank() ? null : input.location().strip();
            Path file;
            if (location == null) {
                file = chooseOnSwing(editorKit);
                if (file == null) {
                    return new OpenResult("not_opened", null, 0,
                            "The user closed the Open dialog. Tell them nothing was opened.");
                }
            } else {
                file = allowed(location, KgclFileChoices.choices(KgclFileChoices.loadRecent(),
                        KgclAgentTools.onSwing(() -> ListKgclFilesToolFactory.ontologyFolder(editorKit))));
                if (file == null) {
                    return new OpenResult("refused", null, 0, "Only a location from list_kgcl_files can be opened: " + location
                            + ". Call list_kgcl_files, or call open_kgcl_file without a location to show the Open "
                            + "dialog.");
                }
            }
            String kgcl = KgclFiles.read(file);
            KgclFileChoices.remember(file);
            String name = file.getFileName().toString();
            KgclAgentTools.onSwing(() -> { KgclReviewTab.review(editorKit, kgcl, name, file); return null; });
            return new OpenResult("opened", name, kgcl.lines().count(),
                    "Tell the user the list is open in the KGCL Review tab, where they check each line and apply.");
        });
    }

    /** The file of this location (a path, or a file: URI) if it is one of the choices, else null. */
    static Path allowed(String location, List<KgclFileChoices.Choice> choices) {
        Path wanted;
        try {
            wanted = (location.startsWith("file:") ? Path.of(URI.create(location)) : Path.of(location))
                    .toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return null;   // not a path or file URI at all
        }
        return choices.stream().map(KgclFileChoices.Choice::file).filter(wanted::equals).findFirst().orElse(null);
    }

    /** The optional "location" field; blank counts as none. */
    static String locationOf(String input) throws Exception {
        JsonNode node = JSON.readTree(input == null || input.isBlank() ? "{}" : input);
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Input must be a JSON object like {\"location\": \"...\"}, got: "
                    + input);
        }
        JsonNode location = node.get("location");
        return location != null && location.isTextual() && !location.asText().isBlank()
                ? location.asText().strip() : null;
    }

    private static Path chooseOnSwing(OWLEditorKit editorKit) throws Exception {
        AtomicReference<File> chosen = new AtomicReference<>();
        Runnable choose = () -> chosen.set(UIUtil.openFile(editorKit.getWorkspace(), "Open KGCL", "KGCL",
                Collections.emptySet()));
        if (SwingUtilities.isEventDispatchThread()) {
            choose.run();
        } else {
            SwingUtilities.invokeAndWait(choose);
        }
        return chosen.get() == null ? null : chosen.get().toPath();
    }

}
