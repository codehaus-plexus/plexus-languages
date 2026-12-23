package org.codehaus.plexus.languages.java.jpms;

/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnJre;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockMakers;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * <strong>NOTE</strong> Eclipse users must disable the <code>Build automatically</code> option,
 * otherwise it'll continually rebuild the project, causing compilations or tests to fail.
 *
 * @author Robert Scholte
 */
@DisabledOnJre(value = JRE.JAVA_8, disabledReason = "Requires Java 9+ Module System")
@ExtendWith(MockitoExtension.class)
class LocationManagerIT {
    // A JDK proxy of the interface, not a mock of a class: see LocationManagerTest.onSetup.
    @Mock(mockMaker = MockMakers.PROXY)
    private ModuleInfoParser asmParser;

    private JavaModuleDescriptor sourceDescriptor;

    private LocationManager locationManager;

    final Path mockModuleInfoJava = Paths.get("src/test/test-data/mock/module-info.java");

    @BeforeEach
    void onSetup() {
        SourceModuleInfoParser sourceParser = new SourceModuleInfoParser() {
            @Override
            public JavaModuleDescriptor fromSourcePath(Path modulePath) {
                return sourceDescriptor;
            }
        };
        locationManager = new LocationManager(sourceParser) {
            @Override
            ModuleInfoParser getBinaryModuleInfoParser(Path jdkHome) {
                return asmParser;
            }
        };
    }

    @Test
    void manifestWithoutReflectRequires() throws Exception {
        Path abc = Paths.get("src/test/test-data/dir.manifest.without/out");
        JavaModuleDescriptor descriptor =
                JavaModuleDescriptor.newModule("base").requires("any").build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(abc)).setMainModuleDescriptor(mockModuleInfoJava);

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathExceptions()).isEmpty();
        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).isEmpty();
        assertThat(result.getClasspathElements()).hasSize(1);
    }

    @Test
    void emptyWithReflectRequires() throws Exception {
        Path abc = Paths.get("src/test/test-data/dir.empty/out");
        JavaModuleDescriptor descriptor =
                JavaModuleDescriptor.newModule("base").requires("a.b.c").build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(abc)).setMainModuleDescriptor(mockModuleInfoJava);

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathExceptions()).hasSize(0);
        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).hasSize(0);
        assertThat(result.getClasspathElements()).hasSize(1);
    }

    @Test
    void resolvePathWithException() {
        Path p = Paths.get("src/test/test-data/jar.empty.invalid.name/101-1.0.0-SNAPSHOT.jar");
        ResolvePathRequest<Path> request = ResolvePathRequest.ofPath(p);
        assertThrows(RuntimeException.class, () -> locationManager.resolvePath(request));
    }

    @Test
    void classicJarNameStartsWithNumber() throws Exception {
        Path p = Paths.get("src/test/test-data/jar.empty.invalid.name/101-1.0.0-SNAPSHOT.jar");
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(p)).setMainModuleDescriptor(mockModuleInfoJava);

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathExceptions()).hasSize(1);
        assertThat(result.getClasspathElements()).hasSize(1);
    }

    /**
     * The tests jar has no descriptor, and the module name derived from its file name is that of the main jar. The
     * first of the two on the path wins, whether or not the file names are read by a jdkHome.
     */
    @ParameterizedTest(name = "tests jar first: {0}")
    @ValueSource(booleans = {false, true})
    void firstOfSameNameWinsWithAndWithoutJdkHome(boolean testsFirst, @TempDir Path dir) throws Exception {
        Path dependency = moduleJar(dir, "dependency", "dependency.jar", "");
        Path main = moduleJar(dir, "mrlib", "mrlib-1.0.jar", "requires dependency;");
        Path tests = emptyJar(dir.resolve("mrlib-1.0-tests.jar"));
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(
                        testsFirst ? tests : main, testsFirst ? main : tests, dependency)
                .setModuleDescriptor(
                        JavaModuleDescriptor.newModule("base").requires("mrlib").build());

        ResolvePathsResult<Path> withoutJdkHome = new LocationManager().resolvePaths(request);
        ResolvePathsResult<Path> withJdkHome =
                new LocationManager().resolvePaths(request.setJdkHome(Paths.get(System.getProperty("java.home"))));

        assertThat(withJdkHome.getModulepathElements()).isEqualTo(withoutJdkHome.getModulepathElements());
        assertThat(withJdkHome.getClasspathElements()).isEqualTo(withoutJdkHome.getClasspathElements());
        assertThat(withJdkHome.getPathExceptions())
                .containsOnlyKeys(withoutJdkHome.getPathExceptions().keySet());

        Path second = testsFirst ? main : tests;
        if (testsFirst) {
            assertThat(withJdkHome.getModulepathElements())
                    .containsOnlyKeys(tests)
                    .containsEntry(tests, ModuleNameSource.FILENAME);
            assertThat(withJdkHome.getClasspathElements()).containsExactly(dependency);
        } else {
            assertThat(withJdkHome.getModulepathElements())
                    .containsOnlyKeys(main, dependency)
                    .containsEntry(main, ModuleNameSource.MODULEDESCRIPTOR);
            assertThat(withJdkHome.getClasspathElements()).isEmpty();
        }
        assertThat(withJdkHome.getPathExceptions()).containsOnlyKeys(second);
        assertThat(withJdkHome.getPathExceptions().get(second))
                .hasMessageContaining("Module 'mrlib' is already on the module path!");
    }

    /** A jar holding the compiled {@code module-info.class} of the given module, and of nothing else. */
    private static Path moduleJar(Path dir, String module, String jarName, String directives) throws IOException {
        Path sources = Files.createDirectories(dir.resolve("src"));
        Path moduleInfo = Files.createDirectories(sources.resolve(module)).resolve("module-info.java");
        String source = "module " + module + " { " + directives + " }";
        Files.write(moduleInfo, source.getBytes(StandardCharsets.UTF_8));
        Path classes = dir.resolve("classes");

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int exitCode = compiler.run(
                null, null, null, "-d", classes.toString(), "--module-source-path", sources.toString(), "-m", module);
        assertThat(exitCode).isZero();

        Path jar = dir.resolve(jarName);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("module-info.class"));
            Files.copy(classes.resolve(module).resolve("module-info.class"), out);
        }
        return jar;
    }

    private static Path emptyJar(Path jar) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        new JarOutputStream(Files.newOutputStream(jar), manifest).close();
        return jar;
    }
}
