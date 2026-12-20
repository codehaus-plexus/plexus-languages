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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Derives the name of an automatic module from its file name, as {@code java.lang.module.ModuleFinder#of} does,
 * for a jar whose only module descriptors are versioned ones above the target release.
 */
final class AutomaticModuleName {
    private static final Pattern DASH_VERSION = Pattern.compile("-(\\d+(\\.|$))");

    private static final Pattern VERSIONED_DESCRIPTOR = Pattern.compile("META-INF/versions/\\d+/module-info\\.class");

    private static final Pattern NON_ALPHANUM = Pattern.compile("[^A-Za-z0-9]");

    private static final Pattern REPEATING_DOTS = Pattern.compile("(\\.)(\\1)+");

    private static final Pattern LEADING_DOTS = Pattern.compile("^\\.");

    private static final Pattern TRAILING_DOTS = Pattern.compile("\\.$");

    /**
     * Words a module name part cannot be, as {@code java.lang.module.ModuleDescriptor} checks them. Not taken from
     * {@code javax.lang.model.SourceVersion}: the plexus-java module does not read {@code java.compiler}.
     */
    private static final Set<String> RESERVED = new HashSet<>(Arrays.asList(
            "abstract",
            "assert",
            "boolean",
            "break",
            "byte",
            "case",
            "catch",
            "char",
            "class",
            "const",
            "continue",
            "default",
            "do",
            "double",
            "else",
            "enum",
            "extends",
            "final",
            "finally",
            "float",
            "for",
            "goto",
            "if",
            "implements",
            "import",
            "instanceof",
            "int",
            "interface",
            "long",
            "native",
            "new",
            "package",
            "private",
            "protected",
            "public",
            "return",
            "short",
            "static",
            "strictfp",
            "super",
            "switch",
            "synchronized",
            "this",
            "throw",
            "throws",
            "transient",
            "try",
            "void",
            "volatile",
            "while",
            "true",
            "false",
            "null"));

    private AutomaticModuleName() {}

    /**
     * Whether the path is a multi-release jar without a root module descriptor and with at least one versioned
     * one. Called only after no descriptor applied for the target release, so every versioned one is newer.
     */
    static boolean hasOnlyVersionedDescriptors(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return false;
        }
        try (JarFile jarFile = new JarFile(path.toFile())) {
            Manifest manifest = jarFile.getManifest();
            if (manifest == null
                    || !"true".equalsIgnoreCase(manifest.getMainAttributes().getValue("Multi-Release"))
                    || jarFile.getJarEntry("module-info.class") != null) {
                return false;
            }
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                if (VERSIONED_DESCRIPTOR
                        .matcher(entries.nextElement().getName())
                        .matches()) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * The automatic module name for the jar's file name.
     *
     * @throws IllegalArgumentException if no legal module name can be derived, where {@code ModuleFinder} fails too
     */
    static String fromFileName(Path jar) {
        String name = jar.getFileName().toString();
        if (name.endsWith(".jar")) {
            name = name.substring(0, name.length() - 4);
        }
        Matcher matcher = DASH_VERSION.matcher(name);
        if (matcher.find()) {
            name = name.substring(0, matcher.start());
        }
        name = NON_ALPHANUM.matcher(name).replaceAll(".");
        name = REPEATING_DOTS.matcher(name).replaceAll(".");
        name = LEADING_DOTS.matcher(name).replaceAll("");
        name = TRAILING_DOTS.matcher(name).replaceAll("");
        if (!isLegalName(name)) {
            throw new IllegalArgumentException("Unable to derive a module name from " + jar.getFileName());
        }
        return name;
    }

    /**
     * Only letters, digits and dots are left at this point, so a part is legal unless it is empty, starts with a
     * digit or is reserved.
     */
    private static boolean isLegalName(String name) {
        for (String part : name.split("\\.", -1)) {
            if (part.isEmpty() || Character.isDigit(part.charAt(0)) || RESERVED.contains(part)) {
                return false;
            }
        }
        return true;
    }
}
