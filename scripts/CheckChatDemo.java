import org.osgi.framework.Bundle;
import org.osgi.framework.launch.FrameworkFactory;
import org.osgi.framework.wiring.FrameworkWiring;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.function.Supplier;
import java.util.jar.JarFile;

/** Checks actual OSGi wiring without starting application bundles or opening a window. */
public class CheckChatDemo {
    public static void main(String[] args) throws Exception {
        if (args.length < 6 || args.length > 7) { throw new IllegalArgumentException("Pass desktop, UI/model/chat/KGCL jars, pizza.owl, and optionally --model."); }
        var desktop = Path.of(args[0]).toAbsolutePath();
        var config = new HashMap<String, String>();
        config.put("org.osgi.framework.storage", Files.createTempDirectory("query-tools-osgi-").toString());
        config.put("org.osgi.framework.bootdelegation", "sun.*,com.sun.*,apple.*,com.apple.*,javax.xml.*");
        config.put("org.osgi.framework.system.packages.extra", "javax.xml.parsers,org.xml.sax,org.xml.sax.ext,org.xml.sax.helpers");
        var framework = ServiceLoader.load(FrameworkFactory.class).findFirst().orElseThrow().newFramework(config);
        framework.init();
        framework.start();
        try {
            var context = framework.getBundleContext();
            Map<String, Bundle> installed = new HashMap<>();
            try (var files = Files.list(desktop.resolve("bundles"))) {
                for (var path : files.filter(p -> p.toString().endsWith(".jar")).toList()) {
                    if (path.getFileName().toString().equals("org.apache.felix.main.jar")) { continue; }
                    try (var jar = new JarFile(path.toFile())) {
                        if (jar.getManifest() != null && jar.getManifest().getMainAttributes().getValue("Bundle-SymbolicName") != null) {
                            var bundle = context.installBundle(path.toUri().toString());
                            installed.put(bundle.getSymbolicName(), bundle);
                        }
                    }
                }
            }
            var ui = context.installBundle(Path.of(args[1]).toAbsolutePath().toUri().toString());
            var model = context.installBundle(Path.of(args[2]).toAbsolutePath().toUri().toString());
            var chat = context.installBundle(Path.of(args[3]).toAbsolutePath().toUri().toString());
            var kgcl = context.installBundle(Path.of(args[4]).toAbsolutePath().toUri().toString());
            if (!framework.adapt(FrameworkWiring.class).resolveBundles(List.of(ui, model, chat, kgcl))) {
                kgcl.start(); // Gives the resolver's specific failure if wiring did not succeed.
                throw new IllegalStateException("UI plugin did not resolve");
            }
            var core = installed.get("org.protege.ai.core");
            var api = installed.get("org.protege.ai.api");
            var owl = installed.get("org.semanticweb.owl.owlapi");
            if (owl == null) {
                owl = installed.values().stream().filter(b -> b.getSymbolicName().contains("owlapi")).findFirst().orElseThrow();
            }
            var managerClass = owl.loadClass("org.semanticweb.owlapi.apibinding.OWLManager");
            Object manager = managerClass.getMethod("createOWLOntologyManager").invoke(null);
            var managerApi = owl.loadClass("org.semanticweb.owlapi.model.OWLOntologyManager");
            Object ontology = managerApi.getMethod("loadOntologyFromOntologyDocument", java.io.File.class)
                    .invoke(manager, Path.of(args[5]).toFile());
            var ontologyApi = owl.loadClass("org.semanticweb.owlapi.model.OWLOntology");
            Object before = ontologyApi.getMethod("getAxioms").invoke(ontology);
            var reviewed = new java.util.concurrent.atomic.AtomicReference<Object>();
            var proposalClass = kgcl.loadClass("edu.stanford.protege.kgcl.ProposeKgclToolFactory");
            var snapshotClass = kgcl.loadClass("edu.stanford.protege.kgcl.ProposeKgclToolFactory$Context");
            var snapshotConstructor = snapshotClass.getDeclaredConstructors()[0];
            snapshotConstructor.setAccessible(true);
            var openerApi = kgcl.loadClass("edu.stanford.protege.kgcl.ProposeKgclToolFactory$ReviewOpener");
            var sessionApi = kgcl.loadClass("edu.stanford.protege.kgcl.ReviewSession");
            var reasonerApi = owl.loadClass("org.semanticweb.owlapi.reasoner.OWLReasoner");
            var openSession = sessionApi.getMethod("open", String.class, ontologyApi, reasonerApi);
            var opener = Proxy.newProxyInstance(openerApi.getClassLoader(), new Class<?>[]{openerApi}, (proxy, method, values) -> {
                if (method.getName().equals("open")) {
                    reviewed.set(openSession.invoke(null, values[0], ontology, null));
                    System.out.println("REVIEW HANDOFF (no desktop window): " + values[0]);
                    return null;
                }
                throw new UnsupportedOperationException(method.getName());
            });
            var createProposal = proposalClass.getDeclaredMethod("tool", java.util.concurrent.Callable.class, openerApi);
            createProposal.setAccessible(true);
            Object proposal = createProposal.invoke(null,
                    (java.util.concurrent.Callable<Object>) () -> snapshotConstructor.newInstance(ontology, null), opener);
            var sourceApi = api.loadClass("org.protege.ai.api.AgentToolSource");
            var factoryApi = api.loadClass("org.protege.ai.api.AgentToolFactory");
            var toolApi = api.loadClass("org.protege.ai.api.AgentTool");
            var kitApi = installed.get("org.protege.editor.owl").loadClass("org.protege.editor.owl.OWLEditorKit");
            var sources = new ArrayList<>();
            for (String name : List.of("ListTabs", "OpenTab", "CloseTab", "ListViews", "OpenView", "CloseView", "SelectEntity")) {
                Object factory = ui.loadClass("edu.stanford.protege.uitools." + name + "ToolFactory").getConstructor().newInstance();
                Object definition = factoryApi.getMethod("getDefinition").invoke(factory);
                Object tool = factoryApi.getMethod("createTool", kitApi).invoke(factory, new Object[]{null});
                sources.add(source(sourceApi, name, definition, tool));
            }
            for (String name : List.of("SearchEntities", "ClassHierarchy", "GetAnnotations", "GetEntityAxioms", "OntologyInfo",
                    "EntitySummary", "PropertyDetails", "ClassRestrictions", "IndividualDetails", "EquivalentClasses")) {
                Object tool = core.loadClass("org.protege.ai.core.query." + name + "Tool")
                        .getConstructor(Supplier.class).newInstance((Supplier<Object>) () -> ontology);
                sources.add(source(sourceApi, name, toolApi.getMethod("getDefinition").invoke(tool), tool));
            }
            for (String name : List.of("RecentOntologies", "OpenOntology")) {
                Object factory = chat.loadClass("edu.stanford.protege.llm.chat." + name + "ToolFactory").getConstructor().newInstance();
                Object definition = factoryApi.getMethod("getDefinition").invoke(factory);
                Object tool = factoryApi.getMethod("createTool", kitApi).invoke(factory, new Object[]{null});
                sources.add(source(sourceApi, name, definition, tool));
            }
            sources.add(source(sourceApi, "ProposeKgcl", toolApi.getMethod("getDefinition").invoke(proposal), proposal));
            for (String name : List.of("ListKgclFiles", "OpenKgclFile")) {
                Object factory = kgcl.loadClass("edu.stanford.protege.kgcl." + name + "ToolFactory").getConstructor().newInstance();
                Object definition = factoryApi.getMethod("getDefinition").invoke(factory);
                Object tool = factoryApi.getMethod("createTool", kitApi).invoke(factory, new Object[]{null});
                sources.add(source(sourceApi, name, definition, tool));
            }
            var serviceClass = core.loadClass("org.protege.ai.core.AgentToolJsonService");
            Object service = serviceClass.getConstructor(Iterable.class).newInstance(sources);
            try {
                Object registry = serviceClass.getMethod("registry").invoke(service);
                var definitions = (List<?>) api.loadClass("org.protege.ai.api.ToolRegistry").getMethod("listTools").invoke(registry);
                if (definitions.size() != 22) { throw new IllegalStateException("Expected 22 registered tools, got " + definitions.size()); }
                Object result = serviceClass.getMethod("execute", String.class, String.class).invoke(service, "get_ontology_info", "{}");
                var resultApi = api.loadClass("org.protege.ai.api.AgentToolResult");
                if (!(Boolean) resultApi.getMethod("isSuccess").invoke(result)) { throw new IllegalStateException(result.toString()); }
                ui.loadClass("edu.stanford.protege.uitools.QueryToolsView").getConstructor().newInstance();
                chat.loadClass("edu.stanford.protege.llm.chat.ChatView").getConstructor().newInstance();
                var registryApi = api.loadClass("org.protege.ai.api.ToolRegistry");
                var jsonApi = api.loadClass("org.protege.ai.api.JsonToolService");
                var adapter = chat.loadClass("edu.stanford.protege.llm.chat.RegistryTools")
                        .getDeclaredMethod("forLangChain4j", registryApi, jsonApi, java.util.function.Consumer.class);
                adapter.setAccessible(true);
                var tools = (Map<?, ?>) adapter.invoke(null, registry, service, (java.util.function.Consumer<String>) System.out::println);
                if (tools.size() != 22) { throw new IllegalStateException("Not all tools reached the model: " + tools.size()); }
                var specApi = model.loadClass("dev.langchain4j.agent.tool.ToolSpecification");
                var executorApi = model.loadClass("dev.langchain4j.service.tool.ToolExecutor");
                var requestApi = model.loadClass("dev.langchain4j.agent.tool.ToolExecutionRequest");
                Object builder = requestApi.getMethod("builder").invoke(null);
                builder.getClass().getMethod("name", String.class).invoke(builder, "get_ontology_info");
                builder.getClass().getMethod("arguments", String.class).invoke(builder, "{}");
                Object request = builder.getClass().getMethod("build").invoke(builder);
                for (var entry : tools.entrySet()) {
                    if ("get_ontology_info".equals(specApi.getMethod("name").invoke(entry.getKey()))) {
                        String answer = (String) executorApi.getMethod("execute", requestApi, Object.class)
                                .invoke(entry.getValue(), request, null);
                        if (!answer.contains("axiomCount")) { throw new IllegalStateException(answer); }
                    }
                }
                kgcl.loadClass("edu.stanford.protege.kgcl.KgclReviewView").getConstructor().newInstance();
                Object ontologyId = ontologyApi.getMethod("getOntologyID").invoke(ontology);
                var ontologyIri = (java.util.Optional<?>) ontologyId.getClass().getMethod("getOntologyIRI").invoke(ontologyId);
                String kgclText = "create class <" + ontologyIri.orElseThrow() + "#DemoPreview> 'demo preview'";
                String input = "{\"kgcl\":\"" + kgclText + "\"}";
                Object preview = serviceClass.getMethod("execute", String.class, String.class).invoke(service, "propose_kgcl", input);
                if (!(Boolean) resultApi.getMethod("isSuccess").invoke(preview)
                        || !resultApi.getMethod("content").invoke(preview).toString().contains("opened_for_review")) {
                    throw new IllegalStateException("Preview failed: " + preview);
                }
                if (reviewed.get() == null) { throw new IllegalStateException("No review session opened"); }
                sessionApi.getMethod("close").invoke(reviewed.getAndSet(null));
                if (!before.equals(ontologyApi.getMethod("getAxioms").invoke(ontology))) {
                    throw new IllegalStateException("Proposal changed ontology");
                }
                System.out.println("OSGi check passed: 22 tools offered to chat; actual KGCL preview handed to review; ontology unchanged.");
                if (args.length == 7 && args[6].equals("--model")) {
                    var openAi = model.loadClass("dev.langchain4j.model.openai.OpenAiChatModel");
                    Object modelBuilder = openAi.getMethod("builder").invoke(null);
                    for (var setting : Map.of("baseUrl", "http://localhost:11434/v1", "apiKey", "none", "modelName", "qwen3:14b").entrySet()) {
                        modelBuilder.getClass().getMethod(setting.getKey(), String.class).invoke(modelBuilder, setting.getValue());
                    }
                    modelBuilder.getClass().getMethod("timeout", java.time.Duration.class).invoke(modelBuilder, java.time.Duration.ofSeconds(180));
                    Object chatModel = modelBuilder.getClass().getMethod("build").invoke(modelBuilder);
                    var sessionClass = chat.loadClass("edu.stanford.protege.llm.chat.ChatSession");
                    var constructor = sessionClass.getDeclaredConstructor(Supplier.class, registryApi, jsonApi, java.util.function.Consumer.class);
                    constructor.setAccessible(true);
                    var calls = new java.util.ArrayList<String>();
                    java.util.function.Consumer<String> trace = call -> { calls.add(call); System.out.println("MODEL TOOL: " + call); };
                    Object conversation = constructor.newInstance((Supplier<Object>) () -> chatModel, registry, service, trace);
                    Object answer = sessionClass.getMethod("ask", String.class).invoke(conversation,
                            "Find Margherita in the active ontology and propose adding the definition 'A demo definition for review.' "
                            + "Open the proposal for review using propose_kgcl. Do not apply changes or open any files.");
                    System.out.println("MODEL ANSWER: " + answer.getClass().getMethod("content").invoke(answer));
                    if (calls.stream().noneMatch(c -> c.startsWith("search_entities ")) || reviewed.get() == null) {
                        throw new IllegalStateException("Model did not complete search -> proposal -> review");
                    }
                    sessionApi.getMethod("close").invoke(reviewed.getAndSet(null));
                    if (!before.equals(ontologyApi.getMethod("getAxioms").invoke(ontology))) {
                        throw new IllegalStateException("Model changed ontology");
                    }
                    System.out.println("REAL MODEL CHECK PASSED: query -> KGCL proposal -> review session; ontology unchanged.");
                }
            } finally { serviceClass.getMethod("dispose").invoke(service); }
        } finally {
            framework.stop();
            framework.waitForStop(10000);
        }
    }

    private static Object source(Class<?> sourceApi, String id, Object definition, Object tool) {
        return Proxy.newProxyInstance(sourceApi.getClassLoader(), new Class<?>[]{sourceApi}, (proxy, method, args) -> switch (method.getName()) {
            case "getId" -> id;
            case "getDefinition" -> definition;
            case "newInstance" -> tool;
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }
}
