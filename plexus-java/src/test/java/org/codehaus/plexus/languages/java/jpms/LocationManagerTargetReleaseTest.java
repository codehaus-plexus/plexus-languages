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
import java.util.Collections;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.codehaus.plexus.languages.java.version.JavaVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * End-to-end coverage of {@link ResolvePathsRequest#setTargetRelease(JavaVersion)}, using the real
 * {@link BinaryModuleInfoParser} against a directory that has a versioned module descriptor for both Java 11
 * and Java 17. Runs on every JDK, including Java 8 (except the toolchain case), since the whole point of the target release setting is to
 * pick the applicable versioned descriptor without relying on the version of the JDK that runs the build.
 */
class LocationManagerTargetReleaseTest {
    private final LocationManager locationManager = new LocationManager();

    private final Path dir = Paths.get("src/test/test-data/dir.mr.target.release/out");

    @Test
    void targetReleaseSelectsItsOwnVersionedDescriptor() throws Exception {
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(dir)).setTargetRelease(JavaVersion.parse("11"));

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathElements().get(dir).name()).isEqualTo("dir.mr.target.release.v11");
    }

    @Test
    void targetReleaseWorksIndependentlyOfTheRunningJdk() throws Exception {
        // On a Java 8 runtime compiling through a Java 9+ toolchain, the running JDK's version must not be used
        // to pick the versioned descriptor - this is the scenario from #237 (Maven 3.9 on JDK 8, --release 17).
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(dir)).setTargetRelease(JavaVersion.parse("17"));

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathElements().get(dir).name()).isEqualTo("dir.mr.target.release.v17");
    }

    @Test
    void targetReleaseBelowEveryVersionedDescriptorSelectsNone() throws Exception {
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(dir)).setTargetRelease(JavaVersion.parse("9"));

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathElements().get(dir)).isNull();
    }

    @Test
    void jarWithOnlyNewerDescriptorsIsAutomaticModuleForTargetRelease(@TempDir Path tempDir) throws Exception {
        // javac --release 9 sees no descriptor in this jar, so it is an automatic module named after the file,
        // even when the JDK running the build would read the Java 11 or 17 descriptor.
        Path jar = multiReleaseJar(tempDir.resolve("mr-target-release-1.0.jar"), null);
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(jar)).setTargetRelease(JavaVersion.parse("9"));

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathExceptions()).isEmpty();
        assertThat(result.getPathElements().get(jar).name()).isEqualTo("mr.target.release");
        assertThat(result.getPathElements().get(jar).isAutomatic()).isTrue();
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_9)
    void jarWithOnlyNewerDescriptorsIsAutomaticModuleForTargetReleaseWithJdkHome(@TempDir Path tempDir)
            throws Exception {
        // The same through a toolchain: the name must not come from a ModuleFinder in the toolchain's JVM either.
        Path jar = multiReleaseJar(tempDir.resolve("mr-target-release-1.0.jar"), null);
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(Collections.singletonList(jar))
                .setJdkHome(Paths.get(System.getProperty("java.home")))
                .setTargetRelease(JavaVersion.parse("9"));

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathExceptions()).isEmpty();
        assertThat(result.getPathElements().get(jar).name()).isEqualTo("mr.target.release");
    }

    @Test
    void singlePathJarWithOnlyNewerDescriptorsIsNamedAfterTheFile(@TempDir Path tempDir) throws Exception {
        Path jar = multiReleaseJar(tempDir.resolve("mr-target-release-1.0.jar"), null);
        ResolvePathRequest<Path> request = ResolvePathRequest.ofPath(jar).setTargetRelease(JavaVersion.parse("9"));

        ResolvePathResult result = locationManager.resolvePath(request);

        assertThat(result.getModuleDescriptor().name()).isEqualTo("mr.target.release");
        assertThat(result.getModuleNameSource()).isEqualTo(ModuleNameSource.FILENAME);
    }

    @Test
    void manifestNameWinsOverTheFileName(@TempDir Path tempDir) throws Exception {
        Path jar = multiReleaseJar(tempDir.resolve("mr-target-release-1.0.jar"), "org.example.lib");
        ResolvePathRequest<Path> request = ResolvePathRequest.ofPath(jar).setTargetRelease(JavaVersion.parse("9"));

        ResolvePathResult result = locationManager.resolvePath(request);

        assertThat(result.getModuleDescriptor().name()).isEqualTo("org.example.lib");
        assertThat(result.getModuleNameSource()).isEqualTo(ModuleNameSource.MANIFEST);
    }

    /** Control: a descriptor that applies to the target release is still read. */
    @Test
    void jarDescriptorForTargetRelease(@TempDir Path tempDir) throws Exception {
        Path jar = multiReleaseJar(tempDir.resolve("mr-target-release-1.0.jar"), null);
        ResolvePathsRequest<Path> request =
                ResolvePathsRequest.ofPaths(Collections.singletonList(jar)).setTargetRelease(JavaVersion.parse("11"));

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathElements().get(jar).name()).isEqualTo("dir.mr.target.release.v11");
    }

    @Test
    void preReleaseTargetRelease() throws Exception {
        ResolvePathsRequest<Path> request = ResolvePathsRequest.ofPaths(Collections.singletonList(dir))
                .setTargetRelease(JavaVersion.parse("11-ea"));

        ResolvePathsResult<Path> result = locationManager.resolvePaths(request);

        assertThat(result.getPathExceptions()).isEmpty();
        assertThat(result.getPathElements().get(dir).name()).isEqualTo("dir.mr.target.release.v11");
    }

    @Test
    void singlePathTargetRelease() throws Exception {
        ResolvePathRequest<Path> request = ResolvePathRequest.ofPath(dir).setTargetRelease(JavaVersion.parse("11"));

        ResolvePathResult result = locationManager.resolvePath(request);

        assertThat(result.getModuleDescriptor().name()).isEqualTo("dir.mr.target.release.v11");
    }

    @Test
    void nullTargetReleaseIsRejected() {
        assertThatThrownBy(() -> ResolvePathsRequest.ofPaths(Collections.singletonList(dir))
                        .setTargetRelease(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ResolvePathRequest.ofPath(dir).setTargetRelease(null))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * Packs the versioned descriptors of {@link #dir} into a multi-release jar without a root descriptor,
     * with an {@code Automatic-Module-Name} if one is given.
     */
    private Path multiReleaseJar(Path jar, String automaticModuleName) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Multi-Release", "true");
        if (automaticModuleName != null) {
            manifest.getMainAttributes().putValue("Automatic-Module-Name", automaticModuleName);
        }
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jarOut = new JarOutputStream(out, manifest)) {
            for (String version : new String[] {"11", "17"}) {
                String entry = "META-INF/versions/" + version + "/module-info.class";
                jarOut.putNextEntry(new JarEntry(entry));
                jarOut.write(Files.readAllBytes(dir.resolve(entry)));
                jarOut.closeEntry();
            }
        }
        return jar;
    }
}
