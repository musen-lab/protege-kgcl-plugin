package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;
import org.protege.ai.api.*;
import org.protege.ai.core.AgentToolJsonService;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static edu.stanford.protege.kgcl.KgclToolContracts.*;
import static org.junit.jupiter.api.Assertions.*;

/** Runs the actual typed proposal tool through the registry's JSON service. */
class ProposeKgclToolFactoryTest {
    @Test
    void validProposalOpensReviewWithoutChangingOntology() throws Exception {
        Pizza pizza = new Pizza();
        var before = pizza.ontology.getAxioms();
        var opened = new AtomicReference<String>();
        var service = service(pizza, opened::set);
        try {
            var result = service.execute("propose_kgcl", "{\"kgcl\":\"create class pizza:Demo 'demo'\"}");
            assertTrue(result.isSuccess(), result.content());
            var value = (ProposalResult) ((AgentToolResult.Success<?>) result).value();
            assertEquals("opened_for_review", value.status());
            assertTrue(value.opened());
            assertTrue(value.axiomChanges() > 0);
            assertEquals("create class pizza:Demo 'demo'", opened.get());
            assertEquals(before, pizza.ontology.getAxioms());
        } finally { service.dispose(); }
    }

    @Test
    void invalidCommandsReturnHintsWithoutOpeningReview() throws Exception {
        Pizza pizza = new Pizza();
        var before = pizza.ontology.getAxioms();
        var service = service(pizza, text -> fail("Invalid proposal must not open a review"));
        try {
            var result = service.execute("propose_kgcl", "{\"kgcl\":\"create node pizza:Demo 'demo'\"}");
            assertTrue(result.isSuccess(), result.content());
            var value = (ProposalResult) ((AgentToolResult.Success<?>) result).value();
            assertEquals("problems", value.status());
            assertFalse(value.opened());
            assertTrue(value.problems().stream().anyMatch(p -> p.hint().contains("create class")));
            assertEquals(before, pizza.ontology.getAxioms());
        } finally { service.dispose(); }
    }

    @Test
    void registryRejectsMalformedInputsAndToolRejectsBlankText() throws Exception {
        var service = service(new Pizza(), text -> fail("Bad input must not open a review"));
        try {
            for (String bad : new String[]{"", "not json", "[]", "{}", "{\"kgcl\":null}", "{\"kgcl\":3}", "{\"kgcl\":\"  \"}"}) {
                var result = service.execute("propose_kgcl", bad);
                assertFalse(result.isSuccess(), bad);
            }
        } finally { service.dispose(); }
    }

    @Test
    void viewFailureDoesNotReportOpenedForReview() throws Exception {
        var service = service(new Pizza(), text -> { throw new IllegalStateException("view failed"); });
        try {
            var result = service.execute("propose_kgcl", "{\"kgcl\":\"create class pizza:Demo 'demo'\"}");
            assertFalse(result.isSuccess());
            assertFalse(result.content().contains("opened_for_review"));
        } finally { service.dispose(); }
    }

    @Test
    void allThreeFactoriesHaveSchemasAndOptionalFileLocation() throws Exception {
        var proposal = ProposeKgclToolFactory.tool(() -> null, text -> {});
        var service = new AgentToolJsonService(List.of(source(proposal),
                source(new ListKgclFilesToolFactory().createTool(null)), source(new OpenKgclFileToolFactory().createTool(null))));
        try {
            assertEquals(3, service.registry().listTools().size());
            for (var definition : service.registry().listTools()) {
                assertTrue(service.findSchemas(definition.name()).isPresent());
            }
            var schema = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                    service.findSchemas("open_kgcl_file").orElseThrow().inputSchema());
            assertFalse(schema.path("required").toString().contains("location"));
            assertFalse(service.execute("open_kgcl_file", "{\"location\":3}").isSuccess());
        } finally { service.dispose(); }
    }

    private static AgentToolJsonService service(Pizza pizza, ProposeKgclToolFactory.ReviewOpener opener) {
        var tool = ProposeKgclToolFactory.tool(() -> new ProposeKgclToolFactory.Context(pizza.ontology, null), opener);
        return new AgentToolJsonService(List.of(source(tool)));
    }

    private static <I, O> AgentToolSource<I, O> source(AgentTool<I, O> tool) {
        return new AgentToolSource<>() {
            public String getId() { return tool.getName(); }
            public AgentToolDefinition<I, O> getDefinition() { return tool.getDefinition(); }
            public AgentTool<I, O> newInstance() { return tool; }
        };
    }
}
