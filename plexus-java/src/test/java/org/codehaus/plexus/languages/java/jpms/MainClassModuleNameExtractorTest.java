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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnJre;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@DisabledOnJre(value = JRE.JAVA_8, disabledReason = "Requires Java 9+ Module System")
public class MainClassModuleNameExtractorTest extends AbstractFilenameModuleNameExtractorTest {
    @Override
    protected ModuleNameExtractor getExtractor() {
        return new ModuleNameExtractor() {
            final MainClassModuleNameExtractor extractor =
                    new MainClassModuleNameExtractor(Paths.get(System.getProperty("java.home")));

            @Override
            public String extract(Path file) throws IOException {
                return extractor.extract(Collections.singletonMap(file, file)).get(file);
            }
        };
    }

    @Test
    void manyUnreadableJars(@TempDir Path dir) throws Exception {
        Map<Path, Path> files = new LinkedHashMap<>();
        // the forked JVM writes a line to stderr for each of these, far more than a pipe buffers
        String name = "not-a-jar-with-a-rather-long-file-name-to-get-a-long-error-message-";
        for (int i = 0; i < 1500; i++) {
            Path file = Files.createFile(dir.resolve(name + i + ".jar"));
            files.put(file, file);
        }
        MainClassModuleNameExtractor extractor =
                new MainClassModuleNameExtractor(Paths.get(System.getProperty("java.home")));

        Map<Path, String> names = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> extractor.extract(files));

        assertThat(names)
                .hasSameSizeAs(files)
                .allSatisfy((file, module) -> assertThat(module).isNull());
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "The fake java is a shell script")
    void failingJavaIsReportedAndItsWorkDirectoryRemoved(@TempDir Path jdkHome) throws Exception {
        fakeJava(jdkHome);
        // present since Java 9
        Files.createFile(Files.createDirectory(jdkHome.resolve("lib")).resolve("jrt-fs.jar"));
        MainClassModuleNameExtractor extractor = new MainClassModuleNameExtractor(jdkHome);

        assertThatThrownBy(() -> extractor.extract(Collections.singletonMap(jdkHome, jdkHome)))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("exit code 3")
                .hasMessageContaining("boom");

        assertThat(workDirectory(jdkHome)).doesNotExist();
    }

    /** A Java 8 cannot read an argument file, so it never gets to read any module name. */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "The fake java is a shell script")
    void failingJavaBeforeModulesGivesNoNames(@TempDir Path jdkHome) throws Exception {
        fakeJava(jdkHome);
        MainClassModuleNameExtractor extractor = new MainClassModuleNameExtractor(jdkHome);

        Map<Path, String> names = extractor.extract(Collections.singletonMap(jdkHome, jdkHome));

        assertThat(names).containsOnlyKeys(jdkHome).containsEntry(jdkHome, null);
        assertThat(workDirectory(jdkHome)).doesNotExist();
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "The fake java is a shell script")
    void interruptWaitsForTheForkedJavaToEnd(@TempDir Path jdkHome) throws Exception {
        // closes its output, so the extractor goes on to wait for it, and does not react to destroy()
        fakeJava(jdkHome, "trap '' TERM", "echo $$ > \"$(dirname \"$0\")/pid\"", "exec sleep 60 >&-");
        MainClassModuleNameExtractor extractor = new MainClassModuleNameExtractor(jdkHome);

        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> extractor.extract(Collections.singletonMap(jdkHome, jdkHome)))
                    .isInstanceOf(InterruptedIOException.class)
                    .hasCauseInstanceOf(InterruptedException.class);
        } finally {
            assertThat(Thread.interrupted()).isTrue();
        }

        String pid = Files.readAllLines(jdkHome.resolve("bin/pid")).get(0);
        assertThat(new ProcessBuilder("kill", "-0", pid).start().waitFor())
                .as("exit code of kill -0, zero while the process is alive")
                .isNotZero();
        assertThat(workDirectory(jdkHome)).doesNotExist();
    }

    @Test
    void workDirectoryRemovedWhenJavaCannotBeStarted(@TempDir Path jdkHome) {
        MainClassModuleNameExtractor extractor = new MainClassModuleNameExtractor(jdkHome);

        Throwable failure = catchThrowable(() -> extractor.extract(Collections.singletonMap(jdkHome, jdkHome)));

        // the message of ProcessBuilder names the directory the process was to run in
        assertThat(failure).isInstanceOf(IOException.class);
        Matcher matcher = Pattern.compile("in directory \"([^\"]+)\"").matcher(failure.getMessage());
        assertThat(matcher.find()).as(failure.getMessage()).isTrue();
        assertThat(Paths.get(matcher.group(1))).doesNotExist();
    }

    @Test
    void pathWithNonAsciiCharactersWithOtherDefaultEncoding(@TempDir Path dir) throws Exception {
        // the file system must be able to name the directory at all, which it cannot with a POSIX locale
        Charset nativeCharset = Charset.forName(System.getProperty("sun.jnu.encoding"));
        assumeTrue(nativeCharset.newEncoder().canEncode("caf\u00e9"));
        // one which writes the directory name with other bytes: ISO-8859-1 and Cp1252 would not differ
        Charset otherCharset =
                StandardCharsets.UTF_8.equals(nativeCharset) ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_8;
        Path jar = Files.createDirectory(dir.resolve("caf\u00e9")).resolve("mrlib-1.0.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        new JarOutputStream(Files.newOutputStream(jar), manifest).close();

        // the default charset is fixed at startup, so the extractor runs in a JVM of its own
        Process process = new ProcessBuilder(
                        Paths.get(System.getProperty("java.home"), "bin", "java")
                                .toString(),
                        "-Dfile.encoding=" + otherCharset.name(),
                        "-cp",
                        System.getProperty("java.class.path"),
                        ExtractorMain.class.getName(),
                        dir.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.US_ASCII))) {
            assertThat(reader.readLine()).isEqualTo("mrlib");
        }
        assertThat(process.waitFor()).isZero();
    }

    /** Prints the module name of the only jar below the directory given. Its path is not passed as an argument. */
    public static class ExtractorMain {
        public static void main(String[] args) throws IOException {
            Path jar;
            try (Stream<Path> files = Files.walk(Paths.get(args[0]))) {
                jar = files.filter(Files::isRegularFile).findFirst().get();
            }
            MainClassModuleNameExtractor extractor =
                    new MainClassModuleNameExtractor(Paths.get(System.getProperty("java.home")));
            System.out.println(
                    extractor.extract(Collections.singletonMap(jar, jar)).get(jar));
        }
    }

    /** A {@code bin/java} which writes down the directory it was started in, and then fails. */
    private static void fakeJava(Path jdkHome) throws IOException {
        fakeJava(jdkHome, "echo boom >&2", "exit 3");
    }

    private static void fakeJava(Path jdkHome, String... commands) throws IOException {
        Path java = Files.createDirectory(jdkHome.resolve("bin")).resolve("java");
        List<String> script = new ArrayList<>(Arrays.asList("#!/bin/sh", "pwd > \"$(dirname \"$0\")/cwd\""));
        script.addAll(Arrays.asList(commands));
        Files.write(java, script, StandardCharsets.US_ASCII);
        Files.setPosixFilePermissions(java, PosixFilePermissions.fromString("rwx------"));
    }

    private static Path workDirectory(Path jdkHome) throws IOException {
        return Paths.get(Files.readAllLines(jdkHome.resolve("bin/cwd")).get(0));
    }
}
