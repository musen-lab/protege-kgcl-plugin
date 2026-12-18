package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the manifest and contents of the built bundle. Runs after packaging, in mvn verify. */
class BundleManifestIT {

    private static JarFile jar;
    private static Attributes manifest;

    @BeforeAll
    static void open() throws IOException {
        jar = new JarFile(System.getProperty("bundle.jar"));
        manifest = jar.getManifest().getMainAttributes();
    }

    /** Splits an OSGi header on the commas between entries, not the ones inside version ranges. */
    private static List<String> entries(String header) {
        return Arrays.stream(manifest.getValue(header).split(",(?=[^\\]\\)]*(?:[\\[(]|$))"))
                     .map(String::trim)
                     .collect(Collectors.toList());
    }

    private static List<String> embedded() {
        return entries("Bundle-ClassPath");
    }

    @Test
    void isASingletonBundle() {
        assertEquals("protege-kgcl-plugin;singleton:=true", manifest.getValue("Bundle-SymbolicName"));
    }

    @Test
    void embedsKgclCoreAndItsDependencies() {
        List<String> embedded = embedded();
        String kgcl = System.getProperty("kgcl.version");

        assertTrue(embedded.contains("kgcl-core-" + kgcl + ".jar"), embedded.toString());
        assertTrue(embedded.stream().anyMatch(j -> j.startsWith("dicer-lib-")), embedded.toString());
        assertTrue(embedded.stream().anyMatch(j -> j.startsWith("antlr4-runtime-")), embedded.toString());
        assertTrue(embedded.stream().anyMatch(j -> j.startsWith("linkml-core-")), embedded.toString());
    }

    @Test
    void embedsOneJacksonVersion() {
        String jackson = System.getProperty("jackson.version");

        List<String> wrong = embedded().stream()
                                       .filter(j -> j.startsWith("jackson-") && !j.startsWith("jackson-annotations-"))
                                       .filter(j -> !j.endsWith("-" + jackson + ".jar"))
                                       .collect(Collectors.toList());
        assertEquals(List.of(), wrong);
    }

    @Test
    void doesNotEmbedWhatProtegeProvides() {
        for (String j : embedded()) {
            assertFalse(j.startsWith("owlapi") || j.startsWith("slf4j") || j.startsWith("guava")
                        || j.startsWith("protege"), j);
        }
    }

    @Test
    void requiresProtegeSixAndOwlApiFive() {
        List<String> imports = entries("Import-Package");

        assertTrue(imports.stream().anyMatch(i -> i.startsWith("org.semanticweb.owlapi.model;version=\"[5.")),
                   imports.toString());
        assertTrue(imports.contains("org.protege.editor.owl.model;version=\"[6.0,7)\""), imports.toString());
        assertTrue(imports.stream().anyMatch(i -> i.startsWith("org.slf4j;")), imports.toString());
    }

    @Test
    void importsTheToolRegistrysApiForProposeKgcl() {
        assertTrue(entries("Import-Package").stream().anyMatch(i -> i.startsWith("org.protege.ai.api;")));
    }

    @Test
    void importsNoJavaPackages() {
        assertTrue(entries("Import-Package").stream().noneMatch(i -> i.startsWith("java.")));
    }

    @Test
    void exportsNothing() {
        assertNull(manifest.getValue("Export-Package"));
    }

    @Test
    void pluginXmlNamesAClassThatIsInTheBundle() throws IOException {
        assertNotNull(jar.getEntry("plugin.xml"));
        String pluginXml;
        try (InputStream in = jar.getInputStream(jar.getEntry("plugin.xml"))) {
            pluginXml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        // Protégé loads each class through this bundle, so each must be in it (or in an imported package).
        Matcher classes = Pattern.compile("<class value=\"([^\"]+)\"").matcher(pluginXml);
        List<String> named = new ArrayList<>();
        while (classes.find()) {
            named.add(classes.group(1));
        }
        assertEquals(List.of("edu.stanford.protege.kgcl.ReviewKgclAction", "edu.stanford.protege.kgcl.KgclReviewView",
                             "edu.stanford.protege.kgcl.KgclReviewTab", "edu.stanford.protege.kgcl.ProposeKgclToolFactory",
                             "edu.stanford.protege.kgcl.GetKgclReviewToolFactory",
                             "edu.stanford.protege.kgcl.ListKgclFilesToolFactory",
                             "edu.stanford.protege.kgcl.OpenKgclFileToolFactory"),
                     named);
        for (String name : named) {
            assertNotNull(jar.getEntry(name.replace('.', '/') + ".class"), name);
        }
        assertNotNull(jar.getEntry("viewconfig-kgclreviewtab.xml"));
    }

    @Test
    void importsWhatTheViewAndTabExtend() {
        List<String> imports = entries("Import-Package");

        assertTrue(imports.stream().anyMatch(i -> i.startsWith("org.protege.editor.owl.ui;")), imports.toString());
        assertTrue(imports.stream().anyMatch(i -> i.startsWith("org.protege.editor.owl.ui.view;")), imports.toString());
    }
}
