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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import org.codehaus.plexus.languages.java.version.JavaVersion;

abstract class AbstractBinaryModuleInfoParser implements ModuleInfoParser {
    @Override
    public JavaModuleDescriptor getModuleDescriptor(Path modulePath) throws IOException {
        return getModuleDescriptor(modulePath, JavaVersion.JAVA_SPECIFICATION_VERSION);
    }

    @Override
    public JavaModuleDescriptor getModuleDescriptor(Path modulePath, JavaVersion jdkVersion) throws IOException {
        if (Files.isDirectory(modulePath)) {
            Path moduleInfo = modulePath.resolve("module-info.class");
            if (!Files.exists(moduleInfo)) {
                Path versionedModuleInfo = findVersionedModuleInfo(modulePath, jdkVersion);
                if (versionedModuleInfo != null) {
                    moduleInfo = versionedModuleInfo;
                }
            }
            try (InputStream in = Files.newInputStream(moduleInfo)) {
                return parse(in);
            }
        }

        try (JarFile jarFile = new JarFile(modulePath.toFile())) {
            JarEntry moduleInfo;
            if (modulePath.toString().toLowerCase().endsWith(".jmod")) {
                moduleInfo = jarFile.getJarEntry("classes/module-info.class");
            } else {
                moduleInfo = jarFile.getJarEntry("module-info.class");

                if (moduleInfo == null && isMultiRelease(jarFile)) {
                    for (int version = jdkVersion.getMajorVersion(); moduleInfo == null && version >= 9; version--) {
                        moduleInfo = jarFile.getJarEntry("META-INF/versions/" + version + "/module-info.class");
                    }
                }
            }

            return moduleInfo != null ? parse(jarFile.getInputStream(moduleInfo)) : null;
        }
    }

    /** Whether the manifest of the jar has {@code Multi-Release: true}. */
    static boolean isMultiRelease(JarFile jarFile) throws IOException {
        Manifest manifest = jarFile.getManifest();

        return manifest != null
                && "true".equalsIgnoreCase(manifest.getMainAttributes().getValue("Multi-Release"));
    }

    /**
     * Finds the module descriptor of a multi-release output directory, which has no {@code module-info.class} at its
     * root but under {@code META-INF/versions/<N>}, the way a multi-release jar does.
     *
     * @param directory the output directory
     * @param jdkVersion the highest version to consider
     * @return the path of the highest applicable versioned descriptor, or {@code null} if there is none
     */
    static Path findVersionedModuleInfo(Path directory, JavaVersion jdkVersion) {
        for (int version = jdkVersion.getMajorVersion(); version >= 9; version--) {
            Path moduleInfo = directory.resolve("META-INF/versions/" + version + "/module-info.class");
            if (Files.exists(moduleInfo)) {
                return moduleInfo;
            }
        }
        return null;
    }

    abstract JavaModuleDescriptor parse(InputStream in) throws IOException;
}
