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

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * Extract the module name by calling the main method with an external JVM
 *
 * @author Robert Scholte
 * @since 1.0.0
 */
public class MainClassModuleNameExtractor {
    private final Path jdkHome;

    public MainClassModuleNameExtractor(Path jdkHome) {
        this.jdkHome = jdkHome;
    }

    /**
     * @param files the jars or directories to get the module name of, by any key
     * @param <T> the type of the keys
     * @return the module name by key, {@code null} for a file which has none
     * @throws IOException when the external JVM cannot be started, or is Java 9 or newer and does not exit
     *             successfully
     */
    public <T> Map<T, String> extract(Map<T, Path> files) throws IOException {
        Path workDir = Files.createTempDirectory("plexus-java_jpms-");
        try {
            return extract(files, workDir);
        } finally {
            delete(workDir);
        }
    }

    private <T> Map<T, String> extract(Map<T, Path> files, Path workDir) throws IOException {
        String classResourcePath = CmdModuleNameExtractor.class.getName().replace('.', '/') + ".class";

        try (InputStream is =
                MainClassModuleNameExtractor.class.getResourceAsStream("/META-INF/versions/9/" + classResourcePath)) {
            if (is == null) {
                return Collections.emptyMap();
            }
            Path target = workDir.resolve(classResourcePath);

            Files.createDirectories(target.getParent());

            Files.copy(is, target);
        }

        // The java launcher passes on the bytes of an @argfile as it does those of the command line, so the JVM
        // decodes them with the native encoding, whatever file.encoding says.
        // Not Files.newBufferedWriter: a path it cannot encode must not fail the extraction of all the others.
        Charset nativeCharset = nativeCharset();
        try (BufferedWriter argsWriter = new BufferedWriter(
                new OutputStreamWriter(Files.newOutputStream(workDir.resolve("args")), nativeCharset))) {
            argsWriter.append("--class-path");
            argsWriter.newLine();

            argsWriter.append(".");
            argsWriter.newLine();

            argsWriter.append(CmdModuleNameExtractor.class.getName());
            argsWriter.newLine();

            for (Path p : files.values()) {
                // make sure the path is surrounded with quotes in case there is space
                argsWriter.append('"');
                // make sure to escape Windows paths
                argsWriter.append(p.toAbsolutePath().toString().replace("\\", "\\\\"));
                argsWriter.append('"');
                argsWriter.newLine();
            }
        }

        // to a file: a pipe nobody reads blocks the process as soon as it is full
        Path errors = workDir.resolve("stderr");

        ProcessBuilder builder = new ProcessBuilder(
                        jdkHome.resolve("bin/java").toAbsolutePath().toString(), "@args")
                .directory(workDir.toFile())
                .redirectError(errors.toFile());

        Process p = builder.start();

        Properties output = new Properties();
        try (InputStream is = p.getInputStream()) {
            output.load(is);
        }

        int exitCode;
        try {
            exitCode = p.waitFor();
        } catch (InterruptedException e) {
            stop(p);
            Thread.currentThread().interrupt();
            InterruptedIOException interrupted = new InterruptedIOException("Interrupted while reading module names");
            interrupted.initCause(e);
            throw interrupted;
        }
        // A java before 9 cannot read an @argfile and fails too, but there are no modules to miss: no names then.
        // jrt-fs.jar is part of every JDK since 9.
        if (exitCode != 0 && Files.exists(jdkHome.resolve("lib/jrt-fs.jar"))) {
            throw new IOException("Reading module names failed, " + jdkHome.resolve("bin/java")
                    + " ended with exit code " + exitCode + ": "
                    + new String(Files.readAllBytes(errors), nativeCharset));
        }

        Map<T, String> moduleNames = new HashMap<>(files.size());
        for (Map.Entry<T, Path> entry : files.entrySet()) {
            moduleNames.put(
                    entry.getKey(),
                    output.getProperty(entry.getValue().toAbsolutePath().toString(), null));
        }

        return moduleNames;
    }

    /** Returns once the process has ended: Windows cannot delete the work directory of a running one. */
    private static void stop(Process process) {
        process.destroy();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            // interrupted once more, the caller restores the interrupt status
            process.destroyForcibly();
        }
    }

    private static Charset nativeCharset() {
        String encoding = System.getProperty("sun.jnu.encoding");
        return encoding != null && Charset.isSupported(encoding) ? Charset.forName(encoding) : Charset.defaultCharset();
    }

    private static void delete(Path directory) {
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // noop, we did our best to clean it up
        }
    }
}
