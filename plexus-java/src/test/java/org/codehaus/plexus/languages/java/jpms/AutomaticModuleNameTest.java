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

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Expected names are those {@code java.lang.module.ModuleFinder#of} derives on JDK 17 for the same file names.
 */
class AutomaticModuleNameTest {
    @ParameterizedTest
    @CsvSource({
        "_x_y_-9.jar, x.y",
        "a..b--c-1.jar, a.b.c",
        "commons-lang3-3.18.0.jar, commons.lang3",
        "foo-bar-2.3.4-SNAPSHOT.jar, foo.bar",
        "guava-33.0-jre.jar, guava",
        "jakarta.inject-api-2.0.1.jar, jakarta.inject.api",
        "lib-v2-1.0.jar, lib.v2",
        "mr-target-release-1.0.jar, mr.target.release",
        "plain.jar, plain",
        "_x-1.jar, x",
        "var-1.jar, var",
        "record-1.jar, record",
    })
    void sameNameAsModuleFinder(String fileName, String moduleName) {
        assertThat(AutomaticModuleName.fromFileName(Paths.get(fileName))).isEqualTo(moduleName);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "x-1a.jar",
                "int-1.0.jar",
                "-1.0.jar",
                "1foo-2.jar",
                "foo.1bar-1.jar",
                "a.int.b-1.jar",
                "true-1.0.jar",
                "null-2.jar",
                "goto-1.jar"
            })
    void noLegalName(String fileName) {
        assertThatThrownBy(() -> AutomaticModuleName.fromFileName(Paths.get(fileName)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void multiReleaseJarWithOnlyVersionedDescriptors(@TempDir Path tempDir) throws Exception {
        Path jar = jar(tempDir.resolve("a.jar"), true, "META-INF/versions/11/module-info.class");
        assertThat(AutomaticModuleName.hasOnlyVersionedDescriptors(jar)).isTrue();
    }

    @Test
    void jarWithRootDescriptor(@TempDir Path tempDir) throws Exception {
        Path jar = jar(tempDir.resolve("a.jar"), true, "module-info.class", "META-INF/versions/11/module-info.class");
        assertThat(AutomaticModuleName.hasOnlyVersionedDescriptors(jar)).isFalse();
    }

    @Test
    void jarWithoutMultiReleaseAttribute(@TempDir Path tempDir) throws Exception {
        Path jar = jar(tempDir.resolve("a.jar"), false, "META-INF/versions/11/module-info.class");
        assertThat(AutomaticModuleName.hasOnlyVersionedDescriptors(jar)).isFalse();
    }

    @Test
    void multiReleaseJarWithoutDescriptor(@TempDir Path tempDir) throws Exception {
        Path jar = jar(tempDir.resolve("a.jar"), true, "META-INF/versions/11/a/A.class");
        assertThat(AutomaticModuleName.hasOnlyVersionedDescriptors(jar)).isFalse();
    }

    @Test
    void jarWithoutManifest(@TempDir Path tempDir) throws Exception {
        Path jar = tempDir.resolve("a.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jarOut = new JarOutputStream(out)) {
            jarOut.putNextEntry(new JarEntry("META-INF/versions/11/module-info.class"));
            jarOut.closeEntry();
        }
        assertThat(AutomaticModuleName.hasOnlyVersionedDescriptors(jar)).isFalse();
    }

    @Test
    void directory(@TempDir Path tempDir) throws Exception {
        assertThat(AutomaticModuleName.hasOnlyVersionedDescriptors(tempDir)).isFalse();
    }

    private static Path jar(Path jar, boolean multiRelease, String... entries) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (multiRelease) {
            manifest.getMainAttributes().putValue("Multi-Release", "true");
        }
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jarOut = new JarOutputStream(out, manifest)) {
            for (String entry : entries) {
                jarOut.putNextEntry(new JarEntry(entry));
                jarOut.closeEntry();
            }
        }
        return jar;
    }
}
