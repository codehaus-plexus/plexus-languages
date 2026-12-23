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

import java.io.File;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import org.codehaus.plexus.languages.java.jpms.JavaModuleDescriptor.JavaRequires.JavaModifier;
import org.codehaus.plexus.languages.java.version.JavaVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnJre;
import org.junit.jupiter.api.condition.JRE;
import org.mockito.MockMakers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class LocationManagerTest {
    private ModuleInfoParser asmParser;

    /** What the fake source parser returns for a path, and for any path not listed. */
    private final Map<Path, JavaModuleDescriptor> sourceDescriptors = new HashMap<>();

    private JavaModuleDescriptor sourceDescriptor;

    private LocationManager locationManager;

    final Path mockModuleInfoJava = Paths.get("src/test/test-data/mock/module-info.java");

    @BeforeEach
    void onSetup() throws Exception {
        // Neither collaborator is a mock of a class: creating one needs Objenesis, which calls
        // ReflectionFactory.newConstructorForSerialization(Class, Constructor), disabled since JDK 28.
        // The binary parser is mocked through its interface with a JDK proxy, the source parser is a fake.
        asmParser = mock(ModuleInfoParser.class, withSettings().mockMaker(MockMakers.PROXY));
        SourceModuleInfoParser sourceParser = new SourceModuleInfoParser() {
            @Override
            public JavaModuleDescriptor fromSourcePath(Path modulePath) {
                return sourceDescriptors.getOrDefault(modulePath, sourceDescriptor);
            }
        };
        locationManager = new LocationManager(sourceParser) {
            @Override
            ModuleInfoParser getBinaryModuleInfoParser(Path jdkHome) {
                return asmParser;
            }
        };

        // LocationManager always calls the 2-arg overload now; delegate it to the 1-arg overload so every
        // existing when(asmParser.getModuleDescriptor(x)) stub below keeps working regardless of which
        // JavaVersion production code passes. Tests that care about the JavaVersion argument itself stub the
        // 2-arg overload explicitly, which takes precedence over this catch-all.
        when(asmParser.getModuleDescriptor(any(Path.class), any(JavaVersion.class)))
                .thenAnswer(invocation -> asmParser.getModuleDescriptor(invocation.getArgument(0, Path.class)));
    }

    @Test
    void noPaths() throws Exception {
        ResolvePathsResult<File> result =
                locationManager.resolvePaths(ResolvePathsRequest.ofFiles(Collections.emptyList()));
        assertThat(result.getMainModuleDescriptor()).isNull();
        assertThat(result.getPathElements()).isEmpty();
        assertThat(result.getModulepathElements()).isEmpty();
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void withUnknownRequires() throws Exception {
        JavaModuleDescriptor descriptor = JavaModuleDescriptor.newModule("base")
                .requires("java.base")
                .requires("jdk.net")
                .build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<File> request = ResolvePathsRequest.ofFiles(Collections.emptyList())
                .setMainModuleDescriptor(mockModuleInfoJava.toFile());

        ResolvePathsResult<File> result = locationManager.resolvePaths(request);

        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).isEmpty();
        assertThat(result.getModulepathElements()).isEmpty();
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void manifestWithReflectRequires() throws Exception {
        Path abc = Paths.get("src/test/test-data/dir.manifest.with/out");
        JavaModuleDescriptor descriptor = JavaModuleDescriptor.newModule("base")
                .requires("auto.by.manifest")
                .build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(abc)).setMainModuleDescriptor(mockModuleInfoJava);

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getModulepathElements().get(abc)).isEqualTo(ModuleNameSource.MANIFEST);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    @DisabledOnJre(value = JRE.JAVA_8, disabledReason = "Versioned descriptors are only read on Java 9+")
    void multiReleaseDirDescriptor() throws Exception {
        Path abc = Paths.get("src/test/test-data/dir.mr.descriptor/out");
        JavaModuleDescriptor descriptor = JavaModuleDescriptor.newModule("base")
                .requires("dir.mr.descriptor")
                .build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(abc)).setMainModuleDescriptor(mockModuleInfoJava);

        when(asmParser.getModuleDescriptor(abc))
                .thenReturn(JavaModuleDescriptor.newModule("dir.mr.descriptor").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getModulepathElements().get(abc)).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void dirDescriptorWithReflectRequires() throws Exception {
        Path abc = Paths.get("src/test/test-data/dir.descriptor/out");
        JavaModuleDescriptor descriptor = JavaModuleDescriptor.newModule("base")
                .requires("dir.descriptor")
                .build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(abc)).setMainModuleDescriptor(mockModuleInfoJava);

        when(asmParser.getModuleDescriptor(abc))
                .thenReturn(JavaModuleDescriptor.newModule("dir.descriptor").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getModulepathElements().get(abc)).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void jarWithAsmRequires() throws Exception {
        Path abc = Paths.get("src/test/test-data/jar.descriptor/asm-6.0_BETA.jar");
        JavaModuleDescriptor descriptor = JavaModuleDescriptor.newModule("base")
                .requires("org.objectweb.asm")
                .build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(abc)).setMainModuleDescriptor(mockModuleInfoJava);

        when(asmParser.getModuleDescriptor(abc))
                .thenReturn(JavaModuleDescriptor.newModule("org.objectweb.asm").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getModulepathElements().get(abc)).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void identicalModuleNames() throws Exception {
        Path pj1 = Paths.get("src/test/test-data/jar.empty/plexus-java-1.0.0-SNAPSHOT.jar");
        Path pj2 = Paths.get("src/test/test-data/jar.empty.2/plexus-java-2.0.0-SNAPSHOT.jar");
        JavaModuleDescriptor descriptor =
                JavaModuleDescriptor.newModule("base").requires("plexus.java").build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Arrays.asList(pj1, pj2)).setMainModuleDescriptor(mockModuleInfoJava);

        when(asmParser.getModuleDescriptor(pj1))
                .thenReturn(JavaModuleDescriptor.newModule("plexus.java").build());
        when(asmParser.getModuleDescriptor(pj2))
                .thenReturn(JavaModuleDescriptor.newModule("plexus.java").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).containsKey(pj1);
        assertThat(result.getModulepathElements()).doesNotContainKey(pj2);
        assertThat(result.getClasspathElements()).isEmpty();
        // duplicate is flagged as an error
        assertThat(result.getPathExceptions()).containsOnlyKeys(pj2);
        assertThat(result.getPathExceptions().get(pj2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Module 'plexus.java' is already on the module path!");
    }

    @Test
    void identicalAutomaticModuleNames() throws Exception {
        Path pj1 = Paths.get("src/test/test-data/jar.empty/plexus-java-1.0.0-SNAPSHOT.jar");
        Path pj2 = Paths.get("src/test/test-data/jar.empty.2/plexus-java-2.0.0-SNAPSHOT.jar");
        JavaModuleDescriptor descriptor =
                JavaModuleDescriptor.newModule("base").requires("plexus.java").build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Arrays.asList(pj1, pj2)).setMainModuleDescriptor(mockModuleInfoJava);

        when(asmParser.getModuleDescriptor(pj1))
                .thenReturn(
                        JavaModuleDescriptor.newAutomaticModule("plexus.java").build());
        when(asmParser.getModuleDescriptor(pj2))
                .thenReturn(
                        JavaModuleDescriptor.newAutomaticModule("plexus.java").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).containsOnlyKeys(pj1);
        assertThat(result.getModulepathElements()).doesNotContainKey(pj2);
        assertThat(result.getClasspathElements()).isEmpty();
        // duplicate is flagged as an error
        assertThat(result.getPathExceptions()).containsOnlyKeys(pj2);
        assertThat(result.getPathExceptions().get(pj2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Module 'plexus.java' is already on the module path!");
    }

    @Test
    void mainJarModuleAndTestJarAutomatic() throws Exception {
        Path pj1 = Paths.get("src/test/test-data/jar.tests/plexus-java-1.0.0-SNAPSHOT.jar");
        Path pj2 = Paths.get("src/test/test-data/jar.tests/plexus-java-1.0.0-SNAPSHOT-tests.jar");
        JavaModuleDescriptor descriptor =
                JavaModuleDescriptor.newModule("base").requires("plexus.java").build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Arrays.asList(pj1, pj2)).setMainModuleDescriptor(mockModuleInfoJava);

        when(asmParser.getModuleDescriptor(pj1))
                .thenReturn(JavaModuleDescriptor.newModule("plexus.java").build());
        when(asmParser.getModuleDescriptor(pj2)).thenReturn(null);

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).containsKey(pj1);
        assertThat(result.getModulepathElements()).doesNotContainKey(pj2);
        assertThat(result.getClasspathElements()).isEmpty();

        // duplicate is flagged as an error
        assertThat(result.getPathExceptions()).containsOnlyKeys(pj2);
        assertThat(result.getPathExceptions().get(pj2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Module 'plexus.java' is already on the module path!");
    }

    @Test
    void nonJar() throws Exception {
        Path p = Paths.get("src/test/test-data/nonjar/pom.xml");

        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(p)).setMainModuleDescriptor(mockModuleInfoJava);

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathExceptions()).hasSize(1);
    }

    @Test
    void additionalModules() throws Exception {
        Path p = Paths.get("src/test/test-data/mock/jar0.jar");

        JavaModuleDescriptor descriptor = JavaModuleDescriptor.newModule("base").build();
        sourceDescriptor = descriptor;
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(Collections.singletonList(p))
                .setMainModuleDescriptor(mockModuleInfoJava)
                .setAdditionalModules(Collections.singletonList("plexus.java"));

        when(asmParser.getModuleDescriptor(p))
                .thenReturn(
                        JavaModuleDescriptor.newAutomaticModule("plexus.java").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getMainModuleDescriptor()).isEqualTo(descriptor);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void resolvePath() throws Exception {
        Path abc = Paths.get("src/test/test-data/mock/jar0.jar");
        ResolvePathRequest<Path> request = ResolvePathRequest.ofPath(abc);

        when(asmParser.getModuleDescriptor(abc))
                .thenReturn(JavaModuleDescriptor.newModule("org.objectweb.asm").build());

        ResolvePathResult result = locationManager.resolvePath(request);

        assertThat(result.getModuleDescriptor())
                .isEqualTo(JavaModuleDescriptor.newModule("org.objectweb.asm").build());
        assertThat(result.getModuleNameSource()).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
    }

    @Test
    void unsetTargetReleaseDefaultsToRunningJdk() throws Exception {
        Path p = Paths.get("src/test/test-data/mock/jar0.jar");
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(Collections.singletonList(p));

        assertThat(request.getTargetRelease()).isEqualTo(JavaVersion.JAVA_SPECIFICATION_VERSION);

        doReturn(JavaModuleDescriptor.newModule("org.objectweb.asm").build())
                .when(asmParser)
                .getModuleDescriptor(p, JavaVersion.JAVA_SPECIFICATION_VERSION);

        locationManager.resolvePaths(request);

        verify(asmParser).getModuleDescriptor(p, JavaVersion.JAVA_SPECIFICATION_VERSION);
    }

    @Test
    void targetReleaseIsPassedToBinaryParser() throws Exception {
        Path p = Paths.get("src/test/test-data/mock/jar0.jar");
        JavaVersion targetRelease = JavaVersion.parse("11");
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(p)).setTargetRelease(targetRelease);

        doReturn(JavaModuleDescriptor.newModule("org.objectweb.asm").build())
                .when(asmParser)
                .getModuleDescriptor(p, targetRelease);

        locationManager.resolvePaths(request);

        verify(asmParser).getModuleDescriptor(p, targetRelease);
    }

    @Test
    void noMatchingProviders() throws Exception {
        Path abc = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path def = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(def).setMainModuleDescriptor(abc).setIncludeAllProviders(true);

        sourceDescriptors.put(
                abc, JavaModuleDescriptor.newModule("abc").uses("device").build());
        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def")
                        .provides("tool", Arrays.asList("java", "javac"))
                        .build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).isEmpty();
        assertThat(result.getClasspathElements()).hasSize(1);
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void mainModuleDescriptorWithProviders() throws Exception {
        Path abc = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path def = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(def).setMainModuleDescriptor(abc).setIncludeAllProviders(true);

        sourceDescriptors.put(
                abc, JavaModuleDescriptor.newModule("abc").uses("tool").build());
        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def")
                        .provides("tool", Arrays.asList("java", "javac"))
                        .build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void mainModuleDescriptorWithProvidersDontIncludeProviders() throws Exception {
        Path abc = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path def = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(def).setMainModuleDescriptor(abc);

        sourceDescriptors.put(
                abc, JavaModuleDescriptor.newModule("abc").uses("tool").build());
        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def")
                        .provides("tool", Arrays.asList("java", "javac"))
                        .build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(1);
        assertThat(result.getModulepathElements()).isEmpty();
        assertThat(result.getClasspathElements()).hasSize(1);
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void transitiveProviders() throws Exception {
        Path abc = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path def = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path ghi = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(def, ghi)
                .setMainModuleDescriptor(abc)
                .setIncludeAllProviders(true);

        sourceDescriptors.put(
                abc, JavaModuleDescriptor.newModule("abc").requires("ghi").build());
        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def")
                        .provides("tool", Arrays.asList("java", "javac"))
                        .build());
        when(asmParser.getModuleDescriptor(ghi))
                .thenReturn(JavaModuleDescriptor.newModule("ghi").uses("tool").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).hasSize(2);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void providersOfNestedServiceType() throws Exception {
        Path abc = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path def = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path ghi = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(def, ghi)
                .setMainModuleDescriptor(abc)
                .setIncludeAllProviders(true);

        sourceDescriptors.put(
                abc, JavaModuleDescriptor.newModule("abc").requires("ghi").build());
        // a module-info.class names a nested type with a $, both in uses and in provides
        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def")
                        .provides("a.Outer$Inner", Arrays.asList("b.Provider"))
                        .build());
        when(asmParser.getModuleDescriptor(ghi))
                .thenReturn(JavaModuleDescriptor.newModule("ghi")
                        .uses("a.Outer$Inner")
                        .build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getModulepathElements()).containsOnlyKeys(def, ghi);
        assertThat(result.getClasspathElements()).isEmpty();
    }

    @Test
    void dontIncludeProviders() throws Exception {
        Path abc = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path def = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path ghi = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(def, ghi).setMainModuleDescriptor(abc);

        sourceDescriptors.put(
                abc, JavaModuleDescriptor.newModule("abc").requires("ghi").build());
        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def")
                        .provides("tool", Arrays.asList("java", "javac"))
                        .build());
        when(asmParser.getModuleDescriptor(ghi))
                .thenReturn(JavaModuleDescriptor.newModule("ghi").uses("tool").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getClasspathElements()).hasSize(1);
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void allowAdditionalModulesWithoutMainDescriptor() throws Exception {
        Path def = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path ghi = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(def, ghi).setAdditionalModules(Collections.singleton("def"));

        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def").build());
        when(asmParser.getModuleDescriptor(ghi))
                .thenReturn(JavaModuleDescriptor.newModule("ghi").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getClasspathElements()).hasSize(1);
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void reuseModuleDescriptor() throws Exception {
        Path def = Paths.get("src/test/test-data/mock/jar0.jar");

        ResolvePathRequest<Path> request1 = ResolvePathRequest.ofPath(def);
        when(asmParser.getModuleDescriptor(def))
                .thenReturn(JavaModuleDescriptor.newModule("def").build());

        ResolvePathResult result1 = locationManager.resolvePath(request1);

        ResolvePathsRequest<Path> request2 = ResolvePathsRequest.ofPaths(def);
        request2.setModuleDescriptor(result1.getModuleDescriptor());

        ResolvePathsResult<Path> result2 = locationManager.resolvePaths(request2);

        assertThat(result1.getModuleDescriptor()).isEqualTo(result2.getMainModuleDescriptor());
    }

    @Test
    void mainModuleDescriptorWithoutParentDirectory() {
        // Relative to the working directory, which has no module descriptor
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(Collections.<Path>emptyList())
                .setMainModuleDescriptor(Paths.get("module-info.class"));

        assertThatThrownBy(() -> new LocationManager().resolvePaths(request)).isInstanceOf(NoSuchFileException.class);
    }

    @Test
    void parseBinaryModuleDescriptor() throws Exception {
        Path descriptorPath = Paths.get("src/test/test-data/dir.descriptor/out/module-info.class");

        ResolvePathResult result = new LocationManager().parseModuleDescriptor(descriptorPath);

        assertThat(result.getModuleNameSource()).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
        assertThat(result.getModuleDescriptor().name()).isEqualTo("org.codehaus.plexus.languages.java.demo");
    }

    @Test
    void parseVersionedBinaryModuleDescriptor() throws Exception {
        Path descriptorPath =
                Paths.get("src/test/test-data/dir.mr.target.release/out/META-INF/versions/17/module-info.class");

        ResolvePathResult result = new LocationManager().parseModuleDescriptor(descriptorPath);

        assertThat(result.getModuleDescriptor().name()).isEqualTo("dir.mr.target.release.v17");
    }

    @Test
    void parseBinaryModuleDescriptorReadsOnlyTheGivenFile() {
        // The directory has no root descriptor, only META-INF/versions/9/module-info.class
        Path descriptorPath = Paths.get("src/test/test-data/dir.mr.descriptor/out/module-info.class");

        assertThatThrownBy(() -> new LocationManager().parseModuleDescriptor(descriptorPath))
                .isInstanceOf(NoSuchFileException.class);
    }

    @Test
    void nullJdkHomeSelectsTheRunningJdk() {
        assertThat(ResolvePathRequest.ofFile(new File("a.jar")).setJdkHome(null).getJdkHome())
                .isNull();
        assertThat(ResolvePathRequest.ofString("a.jar").setJdkHome(null).getJdkHome())
                .isNull();
        assertThat(ResolvePathsRequest.ofFiles(new File("a.jar"))
                        .setJdkHome(null)
                        .getJdkHome())
                .isNull();
        assertThat(ResolvePathsRequest.ofStrings("a.jar").setJdkHome(null).getJdkHome())
                .isNull();
    }

    @Test
    void parseModuleDescriptor() throws Exception {
        Path descriptorPath = Paths.get("src/test/test-data/src.dir/module-info.java");
        sourceDescriptors.put(
                descriptorPath, JavaModuleDescriptor.newModule("a.b.c").build());

        ResolvePathResult result = locationManager.parseModuleDescriptor(descriptorPath);
        assertThat(result.getModuleNameSource()).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
        assertThat(result.getModuleDescriptor().name()).isEqualTo("a.b.c");

        result = locationManager.parseModuleDescriptor(descriptorPath.toFile());
        assertThat(result.getModuleNameSource()).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
        assertThat(result.getModuleDescriptor().name()).isEqualTo("a.b.c");

        result = locationManager.parseModuleDescriptor(descriptorPath.toString());
        assertThat(result.getModuleNameSource()).isEqualTo(ModuleNameSource.MODULEDESCRIPTOR);
        assertThat(result.getModuleDescriptor().name()).isEqualTo("a.b.c");
    }

    @Test
    void transitiveStatic() throws Exception {
        Path moduleA = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path moduleB = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path moduleC = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(moduleB, moduleC).setMainModuleDescriptor(moduleA);

        sourceDescriptors.put(
                moduleA,
                JavaModuleDescriptor.newModule("moduleA").requires("moduleB").build());
        when(asmParser.getModuleDescriptor(moduleB))
                .thenReturn(JavaModuleDescriptor.newModule("moduleB")
                        .requires(Collections.singleton(JavaModifier.STATIC), "moduleC")
                        .build());
        when(asmParser.getModuleDescriptor(moduleC))
                .thenReturn(JavaModuleDescriptor.newModule("moduleC").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).hasSize(1);
        assertThat(result.getClasspathElements()).hasSize(1);
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void directStatic() throws Exception {
        Path moduleA = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path moduleB = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path moduleC = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        Path moduleD = Paths.get("src/test/test-data/mock/jar2.jar"); // any existing file
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(moduleB, moduleC, moduleD).setMainModuleDescriptor(moduleA);
        // .setIncludeStatic( true );

        sourceDescriptors.put(
                moduleA,
                JavaModuleDescriptor.newModule("moduleA")
                        .requires("moduleB")
                        .requires(Collections.singleton(JavaModifier.STATIC), "moduleD")
                        .build());
        when(asmParser.getModuleDescriptor(moduleB))
                .thenReturn(JavaModuleDescriptor.newModule("moduleB")
                        .requires(Collections.singleton(JavaModifier.STATIC), "moduleC")
                        .build());
        when(asmParser.getModuleDescriptor(moduleC))
                .thenReturn(JavaModuleDescriptor.newModule("moduleC").build());
        when(asmParser.getModuleDescriptor(moduleD))
                .thenReturn(JavaModuleDescriptor.newModule("moduleD").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(3);
        assertThat(result.getModulepathElements()).containsOnlyKeys(moduleB, moduleD);
        assertThat(result.getClasspathElements()).containsOnly(moduleC);
        assertThat(result.getPathExceptions()).isEmpty();
    }

    @Test
    void duplicateModule() throws Exception {
        Path moduleA = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path moduleB = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path moduleC = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file

        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(moduleB, moduleC).setMainModuleDescriptor(moduleA);

        sourceDescriptors.put(
                moduleA,
                JavaModuleDescriptor.newModule("moduleA").requires("anonymous").build());
        when(asmParser.getModuleDescriptor(moduleB))
                .thenReturn(JavaModuleDescriptor.newModule("anonymous").build());
        when(asmParser.getModuleDescriptor(moduleC))
                .thenReturn(JavaModuleDescriptor.newModule("anonymous").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(2);
        assertThat(result.getModulepathElements()).containsOnlyKeys(moduleB);
        assertThat(result.getClasspathElements()).isEmpty();
        assertThat(result.getPathExceptions()).hasSize(1);
        // duplicate (module B / module C) is flagged as an error
        assertThat(result.getPathExceptions()).containsOnlyKeys(moduleC);
        assertThat(result.getPathExceptions().get(moduleC))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Module 'anonymous' is already on the module path!");
    }

    @Test
    void staticTransitive() throws Exception {
        Path moduleA = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path moduleB = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path moduleC = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        Path moduleD = Paths.get("src/test/test-data/mock/jar2.jar"); // any existing file
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(moduleB, moduleC, moduleD).setMainModuleDescriptor(moduleA);

        sourceDescriptors.put(
                moduleA,
                JavaModuleDescriptor.newModule("moduleA").requires("moduleB").build());
        when(asmParser.getModuleDescriptor(moduleB))
                .thenReturn(JavaModuleDescriptor.newModule("moduleB")
                        .requires(new HashSet<>(Arrays.asList(JavaModifier.STATIC, JavaModifier.TRANSITIVE)), "moduleC")
                        .build());
        when(asmParser.getModuleDescriptor(moduleC))
                .thenReturn(JavaModuleDescriptor.newModule("moduleC")
                        .requires(new HashSet<>(Collections.singletonList(JavaModifier.STATIC)), "moduleD")
                        .build());
        when(asmParser.getModuleDescriptor(moduleD))
                .thenReturn(JavaModuleDescriptor.newModule("moduleD").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getPathElements()).hasSize(3);
        assertThat(result.getModulepathElements()).containsOnlyKeys(moduleB, moduleC);
        assertThat(result.getClasspathElements()).containsOnly(moduleD);
        assertThat(result.getPathExceptions()).isEmpty();
    }

    /**
     * test case for <a href="https://issues.apache.org/jira/browse/MCOMPILER-481">MCOMPILER-481</a>
     */
    @Test
    void includeDeeperRequiresStatic() throws Exception {
        Path moduleA = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java
        Path moduleB = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path moduleC = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(moduleA, moduleB, moduleC)
                .setMainModuleDescriptor(moduleA)
                .setIncludeStatic(true);
        sourceDescriptors.put(
                moduleA,
                JavaModuleDescriptor.newModule("moduleA").requires("moduleB").build());
        when(asmParser.getModuleDescriptor(moduleB))
                .thenReturn(JavaModuleDescriptor.newModule("moduleB")
                        .requires(Collections.singleton(JavaModifier.STATIC), "moduleC")
                        .build());
        when(asmParser.getModuleDescriptor(moduleC))
                .thenReturn(JavaModuleDescriptor.newModule("moduleC").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getModulepathElements()).containsOnlyKeys(moduleB, moduleC);
    }

    /**
     * test case for <a href="https://issues.apache.org/jira/browse/MCOMPILER-482">MCOMPILER-482</a>
     */
    @Test
    void includeDeeperRequiresStaticTransitive() throws Exception {
        Path moduleA = Paths.get("src/test/test-data/mock/module-info.java"); // some file called module-info.java core
        Path moduleB = Paths.get("src/test/test-data/mock/jar0.jar"); // any existing file
        Path moduleC = Paths.get("src/test/test-data/mock/jar1.jar"); // any existing file
        Path moduleD = Paths.get("src/test/test-data/mock/jar2.jar"); // any existing file
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(moduleA, moduleB, moduleC, moduleD)
                .setMainModuleDescriptor(moduleA)
                .setIncludeStatic(true);
        sourceDescriptors.put(
                moduleA,
                JavaModuleDescriptor.newModule("moduleA").requires("moduleB").build());
        when(asmParser.getModuleDescriptor(moduleB))
                .thenReturn(JavaModuleDescriptor.newModule("moduleB")
                        .requires("moduleC")
                        .requires(new HashSet<>(Arrays.asList(JavaModifier.STATIC, JavaModifier.TRANSITIVE)), "moduleD")
                        .build());
        when(asmParser.getModuleDescriptor(moduleC))
                .thenReturn(JavaModuleDescriptor.newModule("moduleC")
                        .requires(new HashSet<>(Arrays.asList(JavaModifier.STATIC, JavaModifier.TRANSITIVE)), "moduleD")
                        .build());
        when(asmParser.getModuleDescriptor(moduleD))
                .thenReturn(JavaModuleDescriptor.newModule("moduleD").build());

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);
        assertThat(result.getModulepathElements()).containsOnlyKeys(moduleB, moduleC, moduleD);
    }
}
